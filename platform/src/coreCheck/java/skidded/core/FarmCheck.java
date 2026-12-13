package skidded.core;

import static skidded.core.CoreCheck.check;
import static skidded.core.PvpCheck.list;
import static skidded.core.PvpCheck.set;
import static skidded.core.SpeedrunCheck.printed;
import static skidded.core.SpeedrunCheck.ticks;
import static skidded.core.SpeedrunCheck.with;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import skidded.core.math.BlockPos;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.module.BlockView;
import skidded.core.module.ContainerView;
import skidded.core.module.Dimension;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Hotbar;
import skidded.core.module.ItemView;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Modules;
import skidded.core.module.PlayerView;
import skidded.core.module.farm.AutoBreed;
import skidded.core.module.farm.AutoEat;
import skidded.core.module.farm.AutoFarm;
import skidded.core.module.farm.AutoFish;
import skidded.core.module.farm.AutoReplant;
import skidded.core.module.farm.AutoShear;
import skidded.core.module.farm.AutoTool;
import skidded.core.module.farm.ChestOrganizer;
import skidded.core.module.farm.ShulkerUnload;
import skidded.core.module.farm.Tools;
import skidded.core.module.farm.XpFarmLoop;

/** Checks of the farm modules: the hotbar, then each module against a simulated world, then their ranges. */
final class FarmCheck {
    private FarmCheck() {
    }

    static void run() {
        hotbar();
        tools();
        autoFarm();
        autoReplant();
        farmCycle();
        autoTool();
        autoEat();
        autoFish();
        autoBreed();
        autoShear();
        chestOrganizer();
        shulkerUnload();
        xpFarmLoop();
        registry();
    }

    // --- helpers

    static PlayerView me(double x, double y, double z, int slot, int food, double health, ItemView[] hotbar) {
        return new PlayerView(new Vec3(x, y, z), Rotation.of(0, 0), Vec3.ZERO, true, false, false, false, health, food, 1.62, slot, Dimension.OVERWORLD, hotbar);
    }

    static EntityView animal(int id, EntityKind kind, double x, double y, double z, boolean baby, boolean canBreed, boolean shearable) {
        return new EntityView(id, kind, new Vec3(x, y, z), Vec3.ZERO, 0.9, 1.4, 10, 0, baby, canBreed, shearable, "e" + id);
    }

    private static EntityView bobber(int id, double x, double y, double z) {
        return new EntityView(id, EntityKind.FISHING_BOBBER, new Vec3(x, y, z), Vec3.ZERO, 0.25, 0.25, 0, 0, false, false, false, "bobber");
    }

    private static void block(FakeHost host, int x, int y, int z, String id, int age) {
        host.blocks.put(new BlockPos(x, y, z), new BlockView(id, age));
    }

    /** Changes the FakeHost player's hunger without touching anything else. */
    private static void food(FakeHost host, int food) {
        PlayerView p = host.player;
        ItemView[] bar = new ItemView[9];
        for (int i = 0; i < 9; i++) bar[i] = p.hotbar(i);
        host.player = new PlayerView(p.pos, p.rotation, p.velocity, p.onGround, p.inWater, p.sprinting, p.sneaking, p.health, food, p.eyeHeight, p.selectedSlot, p.dimension, bar);
    }

    /** Replaces the content of a hotbar slot. */
    private static void hold(FakeHost host, int slot, String id) {
        PlayerView p = host.player;
        ItemView[] bar = new ItemView[9];
        for (int i = 0; i < 9; i++) bar[i] = i == slot ? (id.isEmpty() ? ItemView.EMPTY : new ItemView(id, 1)) : p.hotbar(i);
        host.player = new PlayerView(p.pos, p.rotation, p.velocity, p.onGround, p.inWater, p.sprinting, p.sneaking, p.health, p.food, p.eyeHeight, p.selectedSlot, p.dimension, bar);
    }

    /** Ticks n times; each break by a module removes the block, each seed placement puts a young sprout (the simulated world responds to the gestures). */
    private static void tickWorld(ModuleManager m, FakeHost host, int n) {
        for (int i = 0; i < n; i++) {
            int before = host.actions.size();
            m.tick();
            for (int k = before; k < host.actions.size(); k++) {
                String a = host.actions.get(k);
                if (a.startsWith("break ")) {
                    int[] p = coords(a.substring(6));
                    block(host, p[0], p[1], p[2], "air", -1);
                } else if (a.startsWith("useBlock ")) {
                    int[] p = coords(a.substring(9));
                    block(host, p[0], p[1] + 1, p[2], "wheat", 0);
                }
            }
        }
    }

    private static int[] coords(String text) {
        String[] parts = text.split(",");
        return new int[] {Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }

    /** A container: the ids given in order ("": empty slot), each stack of size its rank + 1, then the empty inventory. */
    private static ContainerView chest(String title, int slots, String... ids) {
        ItemView[] items = new ItemView[slots + 36];
        for (int i = 0; i < items.length; i++) items[i] = i < ids.length && !ids[i].isEmpty() ? new ItemView(ids[i], i + 1) : ItemView.EMPTY;
        return new ContainerView(title, slots, items);
    }

    private static List<String> stacks(ContainerView c) {
        List<String> list = new ArrayList<String>();
        for (int i = 0; i < c.containerSlots; i++) {
            if (!c.slot(i).isEmpty()) list.add(c.slot(i).id + ":" + c.slot(i).count);
        }
        Collections.sort(list);
        return list;
    }

    /** The ids in ascending order, then only empty slots. */
    private static boolean sortedOrder(ContainerView c) {
        String previous = "";
        boolean ended = false;
        for (int i = 0; i < c.containerSlots; i++) {
            if (c.slot(i).isEmpty()) {
                ended = true;
            } else if (ended || c.slot(i).id.compareTo(previous) < 0) {
                return false;
            } else {
                previous = c.slot(i).id;
            }
        }
        return true;
    }

    private static int printedCount(FakeHost host, String part) {
        int n = 0;
        for (String s : host.printed) {
            if (s.contains(part)) n++;
        }
        return n;
    }

    // --- Hotbar

    private static void hotbar() {
        PlayerView p = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("stick", "", "apple", "", "bread"));
        check(Hotbar.find(p, id -> id.equals("apple")) == 2 && Hotbar.find(p, id -> id.startsWith("b")) == 4 && Hotbar.find(p, id -> id.equals("nope")) == -1,
                "hotbar search: first matching slot, empty slots ignored");
        FakeHost host = new FakeHost("1.16.5");
        host.player = p;
        Hotbar h = new Hotbar();
        check(!h.active(), "nothing remembered at the start");
        h.select(host, host.player, 0);
        check(host.actions.isEmpty() && !h.active(), "already on the slot: no gesture");
        h.select(host, host.player, 3);
        check(host.did("slot 3") && h.active() && host.player.selectedSlot == 3, "takes slot 3");
        h.select(host, host.player, 5);
        check(host.did("slot 5") && host.count("slot") == 2, "then slot 5");
        h.restore(host, host.player);
        check(host.player.selectedSlot == 0 && !h.active(), "gives back the original slot (0), not the in-between one");
        h.select(host, host.player, 3);
        host.selectSlot(6);   // the player picks another slot
        int gestures = host.count("slot");
        h.restore(host, host.player);
        check(host.count("slot") == gestures && host.player.selectedSlot == 6 && !h.active(), "slot changed by the player: nothing is given back");
        h.select(host, host.player, 3);
        host.selectSlot(1);
        h.select(host, host.player, 5);
        h.restore(host, host.player);
        check(host.player.selectedSlot == 1, "the player changes slot between two takes: theirs (1) is given back");
    }

    // --- Tools

    private static void tools() {
        String[][] kinds = {{"stone", "pickaxe"}, {"cobblestone", "pickaxe"}, {"diamond_ore", "pickaxe"}, {"obsidian", "pickaxe"}, {"sandstone", "pickaxe"},
                {"mud_bricks", "pickaxe"}, {"iron_door", "pickaxe"}, {"ender_chest", "pickaxe"}, {"unknown_block", "pickaxe"},
                {"oak_log", "axe"}, {"oak_planks", "axe"}, {"chest", "axe"}, {"crafting_table", "axe"}, {"oak_door", "axe"},
                {"dirt", "shovel"}, {"grass_block", "shovel"}, {"sand", "shovel"}, {"gravel", "shovel"}, {"soul_sand", "shovel"},
                {"white_wool", "shears"}, {"oak_leaves", "shears"}, {"cobweb", "shears"}};
        for (String[] k : kinds) check(Tools.kind(k[0]).equals(k[1]), k[0] + " : " + k[1] + " expected, " + Tools.kind(k[0]) + " got");
        PlayerView p = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("apple", "wooden_pickaxe", "iron_pickaxe", "diamond_axe", "stone_pickaxe", "golden_pickaxe", "shears"));
        check(Tools.best(p, "stone") == 2, "best material: iron before stone, gold and wood");
        check(Tools.best(p, "oak_log") == 3 && Tools.best(p, "white_wool") == 6, "diamond axe, shears");
        check(Tools.best(p, "dirt") == -1, "no shovel: -1");
        p = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("netherite_pickaxe", "diamond_pickaxe", "iron_pickaxe_x", "stick"));
        check(Tools.best(p, "stone") == 0, "netherite before diamond, an item that ends differently is not a pickaxe");
    }

    // --- AutoFarm

    private static void autoFarm() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar());
        block(host, 1, 64, 0, "wheat", 7);
        block(host, 0, 64, 1, "wheat", 3);
        block(host, -3, 64, 0, "beetroots", 3);
        block(host, 0, 64, -2, "nether_wart", 2);
        block(host, 5, 64, 0, "carrots", 7);
        block(host, 2, 64, 2, "stone", -1);
        ModuleManager m = with(host, new AutoFarm());
        m.tick();
        check(host.did("break 1,64,0") && host.count("break") == 1, "harvests the nearest ripe crop: " + host.actions);
        host.blocks.remove(new BlockPos(1, 64, 0));
        m.tick();
        check(host.count("break") == 1, "autofarm.delay 2: one tick of pause");
        m.tick();
        check(host.did("break -3,64,0") && host.count("break") == 2, "then the beetroot (ripe at age 3)");
        host.blocks.remove(new BlockPos(-3, 64, 0));
        ticks(m, 10);
        check(host.count("break") == 2, "neither the young wheat (age 3), nor the wart (age 2), nor the stone, nor the carrot at 5 blocks: " + host.actions);
        set(m, "autofarm.range", "6");
        m.tick();
        check(host.did("break 5,64,0") && host.count("break") == 3, "autofarm.range 6: the carrot is in range");
        host.blocks.remove(new BlockPos(5, 64, 0));
        set(m, "autofarm.delay", "1");
        block(host, 1, 64, 1, "wheat", 7);
        block(host, -1, 64, 1, "potatoes", 7);
        tickWorld(m, host, 4);
        check(host.count("break") == 5, "autofarm.delay 1: one block per tick");
        block(host, 2, 64, 0, "wheat", 7);
        host.inWorld = false;
        ticks(m, 5);
        check(host.count("break") == 5, "outside a game: nothing");
    }

    // --- AutoReplant

    private static void autoReplant() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("iron_sword", "", "", "wheat_seeds", "", "nether_wart"));
        block(host, 1, 63, 0, "farmland", 0);
        block(host, 1, 64, 0, "air", -1);
        ModuleManager m = with(host, new AutoReplant());
        m.tick();
        check(host.did("slot 3") && host.count("useBlock") == 0, "takes the seeds before planting: " + host.actions);
        m.tick();
        check(host.did("useBlock 1,63,0") && host.count("useBlock") == 1, "plants on the tilled soil");
        block(host, 1, 64, 0, "wheat", 0);
        ticks(m, 2);
        check(!host.did("slot 0") && host.player.selectedSlot == 3, "the slot is not given back right away");
        ticks(m, 8);
        check(host.did("slot 0") && host.player.selectedSlot == 0, "nothing left to plant: the original slot is given back");
        block(host, 0, 63, 1, "soul_sand", -1);
        block(host, 0, 64, 1, "air", -1);
        ticks(m, 2);
        check(host.did("slot 5") && host.did("useBlock 0,63,1"), "Nether wart on soul sand: " + host.actions);

        FakeHost noSeed = new FakeHost("1.16.5");
        noSeed.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("iron_sword", "nether_wart"));
        block(noSeed, 1, 63, 0, "farmland", 0);
        block(noSeed, 1, 64, 0, "air", -1);
        ticks(with(noSeed, new AutoReplant()), 5);
        check(noSeed.actions.isEmpty(), "tilled soil but only warts in the hotbar: nothing");

        FakeHost inHand = new FakeHost("1.16.5");
        inHand.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("wheat_seeds", "carrot"));
        block(inHand, 1, 63, 0, "farmland", 0);
        block(inHand, 1, 64, 0, "air", -1);
        with(inHand, new AutoReplant()).tick();
        check(inHand.did("useBlock 1,63,0") && inHand.count("slot") == 0, "seed already in hand: plants right away");

        FakeHost blocked = new FakeHost("1.16.5");
        blocked.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("wheat_seeds"));
        block(blocked, 1, 63, 0, "farmland", 0);
        block(blocked, 1, 64, 0, "water", -1);
        block(blocked, -1, 63, 0, "farmland", 0);
        block(blocked, -1, 64, 0, "wheat", 2);
        block(blocked, 5, 63, 5, "farmland", 0);
        block(blocked, 5, 64, 5, "air", -1);
        block(blocked, 2, 63, 0, "dirt", -1);
        block(blocked, 2, 64, 0, "air", -1);
        ticks(with(blocked, new AutoReplant()), 5);
        check(blocked.actions.isEmpty(), "water or crop above, soil out of range, untilled soil: nothing: " + blocked.actions);

        FakeHost two = new FakeHost("1.16.5");
        two.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("wheat_seeds"));
        block(two, 1, 63, 0, "farmland", 0);
        block(two, 1, 64, 0, "air", -1);
        block(two, -2, 63, 0, "farmland", 0);
        block(two, -2, 64, 0, "air", -1);
        ModuleManager mt = with(two, new AutoReplant());
        ticks(mt, 3);
        check(two.count("useBlock") == 2, "autoreplant.delay 2: a gesture, a pause, a gesture: " + two.actions);
    }

    /** AutoFarm and AutoReplant together on a field of 24 ripe plants: each one is harvested then replanted, once. */
    private static void farmCycle() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("iron_hoe", "wheat_seeds"));
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                if (x == 0 && z == 0) continue;
                block(host, x, 63, z, "farmland", 0);
                block(host, x, 64, z, "wheat", 7);
            }
        }
        ModuleManager m = with(host, new AutoFarm());
        m.register(new AutoReplant());
        check(m.enable("AutoReplant") == null, "AutoReplant enables alongside AutoFarm");
        tickWorld(m, host, 250);
        check(host.count("break") == 24 && host.count("useBlock") == 24, "24 plants: 24 harvests, 24 plantings: " + host.count("break") + " / " + host.count("useBlock"));
        boolean all = true;
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                BlockView above = host.blocks.get(new BlockPos(x, 64, z));
                if (!(x == 0 && z == 0) && (above == null || !above.id.equals("wheat") || above.age != 0)) all = false;
            }
        }
        check(all, "every cell holds a young sprout");
        check(host.player.selectedSlot == 0, "the hotbar returns to the original slot");
    }

    // --- AutoTool

    private static void autoTool() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("apple", "wooden_pickaxe", "iron_pickaxe", "diamond_axe", "stone_shovel", "shears"));
        block(host, 2, 64, 0, "stone", -1);
        block(host, 3, 64, 0, "oak_log", -1);
        block(host, 4, 64, 0, "dirt", -1);
        block(host, 5, 64, 0, "white_wool", -1);
        block(host, 6, 64, 0, "air", -1);
        host.crosshairBlock = new BlockPos(2, 64, 0);
        ModuleManager m = with(host, new AutoTool());
        ticks(m, 3);
        check(host.count("slot") == 0, "attack button released: the hotbar is left alone");
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.did("slot 2") && host.count("slot") == 1, "stone: the iron pickaxe");
        ticks(m, 3);
        check(host.count("slot") == 1, "no extra gesture while the block stays the same");
        host.crosshairBlock = new BlockPos(3, 64, 0);
        m.tick();
        check(host.did("slot 3"), "log: the axe");
        host.crosshairBlock = new BlockPos(4, 64, 0);
        m.tick();
        check(host.did("slot 4"), "dirt: the shovel");
        host.crosshairBlock = new BlockPos(5, 64, 0);
        m.tick();
        check(host.did("slot 5"), "wool: the shears");
        host.crosshairBlock = new BlockPos(6, 64, 0);
        host.down.put(Key.ATTACK, false);
        ticks(m, 4);
        check(!host.did("slot 0"), "not given back before five ticks");
        m.tick();
        check(host.did("slot 0") && host.player.selectedSlot == 0, "five ticks after the attack ends: the original slot");

        FakeHost none = new FakeHost("1.16.5");
        none.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("apple"));
        block(none, 2, 64, 0, "stone", -1);
        none.crosshairBlock = new BlockPos(2, 64, 0);
        none.down.put(Key.ATTACK, true);
        ticks(with(none, new AutoTool()), 5);
        check(none.actions.isEmpty(), "no tool in the hotbar: nothing");

        FakeHost air = new FakeHost("1.16.5");
        air.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("apple", "iron_pickaxe"));
        block(air, 2, 64, 0, "air", -1);
        air.crosshairBlock = new BlockPos(2, 64, 0);
        air.down.put(Key.ATTACK, true);
        ticks(with(air, new AutoTool()), 3);
        check(air.actions.isEmpty(), "air block targeted: nothing");

        FakeHost keep = new FakeHost("1.16.5");
        keep.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("apple", "wooden_pickaxe", "iron_pickaxe"));
        block(keep, 2, 64, 0, "stone", -1);
        keep.crosshairBlock = new BlockPos(2, 64, 0);
        keep.down.put(Key.ATTACK, true);
        ModuleManager mk = with(keep, new AutoTool());
        set(mk, "autotool.restore", "false");
        mk.tick();
        keep.down.put(Key.ATTACK, false);
        ticks(mk, 10);
        check(keep.player.selectedSlot == 2 && keep.count("slot") == 1, "autotool.restore false: the pickaxe stays in hand");

        FakeHost user = new FakeHost("1.16.5");
        user.player = me(0.5, 64, 0.5, 0, 20, 20, FakeHost.hotbar("apple", "wooden_pickaxe", "iron_pickaxe"));
        block(user, 2, 64, 0, "stone", -1);
        user.crosshairBlock = new BlockPos(2, 64, 0);
        user.down.put(Key.ATTACK, true);
        ModuleManager mu = with(user, new AutoTool());
        mu.tick();
        user.selectSlot(1);
        user.down.put(Key.ATTACK, false);
        int gestures = user.count("slot");
        ticks(mu, 10);
        check(user.count("slot") == gestures && user.player.selectedSlot == 1, "the player picked another slot: the module does not take it back");
    }

    // --- AutoEat

    private static void autoEat() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0.5, 64, 0.5, 0, 10, 20, FakeHost.hotbar("stone_pickaxe", "", "bread", "", "cooked_beef"));
        ModuleManager m = with(host, new AutoEat());
        m.tick();
        check(host.did("slot 4") && !host.isDown(Key.USE), "hunger 10: takes the best food in the list (meat before bread)");
        m.tick();
        check(host.isDown(Key.USE), "then holds right-click");
        ticks(m, 5);
        check(host.isDown(Key.USE), "while hunger stays low, it eats");
        food(host, 18);
        m.tick();
        check(!host.isDown(Key.USE) && host.did("hold USE false") && host.player.selectedSlot == 0, "hunger 18: releases and gives back the original slot");
        ticks(m, 5);
        check(host.count("hold USE true") == 1, "full: it does not eat again");
        food(host, 15);
        ticks(m, 3);
        check(host.count("hold USE true") == 1, "hunger 15: above the threshold of 14");
        food(host, 14);
        ticks(m, 3);
        check(host.count("hold USE true") == 2, "hunger 14: at the threshold, it eats");
        food(host, 20);
        m.tick();
        // hunger does not rise: the 40-tick limit releases anyway
        food(host, 10);
        int releases = host.count("hold USE false");
        ticks(m, 50);
        check(host.count("hold USE false") > releases, "hunger does not rise: releases after 40 ticks");

        FakeHost listed = new FakeHost("1.16.5");
        listed.player = me(0.5, 64, 0.5, 0, 10, 20, FakeHost.hotbar("stone_pickaxe", "", "bread", "", "cooked_beef"));
        ModuleManager ml = with(listed, new AutoEat());
        set(ml, "autoeat.foods", "bread");
        ml.tick();
        check(listed.did("slot 2"), "autoeat.foods: bread only");

        FakeHost noFood = new FakeHost("1.16.5");
        noFood.player = me(0.5, 64, 0.5, 0, 3, 20, FakeHost.hotbar("stone_pickaxe", "rotten_flesh", "golden_apple"));
        ticks(with(noFood, new AutoEat()), 5);
        check(noFood.actions.isEmpty(), "neither rotten flesh nor golden apple in the list: nothing");

        FakeHost swapped = new FakeHost("1.16.5");
        swapped.player = me(0.5, 64, 0.5, 0, 10, 20, FakeHost.hotbar("stone_pickaxe", "bread"));
        ModuleManager ms = with(swapped, new AutoEat());
        ticks(ms, 3);
        check(swapped.isDown(Key.USE), "it eats");
        hold(swapped, 1, "stick");
        ms.tick();
        check(!swapped.isDown(Key.USE) && swapped.player.selectedSlot == 0, "the held item is no longer food: releases");

        FakeHost off = new FakeHost("1.16.5");
        off.player = me(0.5, 64, 0.5, 0, 10, 20, FakeHost.hotbar("stone_pickaxe", "bread"));
        ModuleManager mo = with(off, new AutoEat());
        ticks(mo, 3);
        mo.disable("AutoEat");
        check(!off.isDown(Key.USE) && off.player.selectedSlot == 0, "module cut while eating: releases and gives back the slot");

        FakeHost away = new FakeHost("1.16.5");
        away.player = me(0.5, 64, 0.5, 0, 3, 20, FakeHost.hotbar("bread"));
        away.inWorld = false;
        ticks(with(away, new AutoEat()), 5);
        check(away.actions.isEmpty(), "outside a game: nothing");

        FakeHost left = new FakeHost("1.16.5");
        left.player = me(0.5, 64, 0.5, 0, 10, 20, FakeHost.hotbar("bread"));
        ModuleManager mleft = with(left, new AutoEat());
        ticks(mleft, 2);
        check(left.isDown(Key.USE), "it eats before leaving");
        left.inWorld = false;
        mleft.tick();
        check(!left.isDown(Key.USE) && left.did("hold USE false"), "game left while eating: right-click is released");
        left.inWorld = true;
        food(left, 20);
        ticks(mleft, 3);
        check(left.count("hold USE false") == 1 && !left.isDown(Key.USE), "back in game, full: nothing more to release");
    }

    // --- AutoFish

    private static void autoFish() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("fishing_rod"));
        ModuleManager m = with(host, new AutoFish());
        m.tick();
        check(host.count("click USE") == 1, "rod in hand, no bobber: it casts");
        host.entities = list(bobber(9, 3, 63.0, 3));
        ticks(m, 45);
        check(host.count("click USE") == 1, "steady bobber: nothing");
        host.entities = list(bobber(9, 3, 62.7, 3));
        m.tick();
        check(host.count("click USE") == 2, "the bobber dips by 0.3: it reels in");
        host.entities = list();
        ticks(m, 19);
        check(host.count("click USE") == 2, "no recast before autofish.delay (20) ticks");
        m.tick();
        check(host.count("click USE") == 3, "then it recasts");

        FakeHost flight = new FakeHost("1.16.5");
        flight.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("fishing_rod"));
        ModuleManager mf = with(flight, new AutoFish());
        set(mf, "autofish.cast", "false");
        double y = 70;
        for (int i = 0; i < 10; i++) {
            flight.entities = list(bobber(10, 3, y, 3));
            mf.tick();
            y -= 0.7;
        }
        check(flight.count("click USE") == 0, "the bobber falls in flight: that is not a bite");
        flight.entities = list(bobber(10, 3, 63.0, 3));
        ticks(mf, 40);
        flight.entities = list(bobber(10, 3, 62.5, 3));
        mf.tick();
        check(flight.count("click USE") == 1, "then, settled on the water, it reacts to the bite");
        set(mf, "autofish.threshold", "0.5");
        flight.entities = list(bobber(10, 3, 63.0, 3));
        ticks(mf, 40);
        flight.entities = list(bobber(10, 3, 62.7, 3));
        mf.tick();
        check(flight.count("click USE") == 1, "autofish.threshold 0.5: a drop of 0.3 is not enough");

        FakeHost far = new FakeHost("1.16.5");
        far.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("fishing_rod"));
        ModuleManager mr = with(far, new AutoFish());
        set(mr, "autofish.cast", "false");
        far.entities = list(bobber(11, 60, 63.0, 0), bobber(12, 3, 63.0, 3));
        ticks(mr, 45);
        far.entities = list(bobber(11, 60, 62.0, 0), bobber(12, 3, 63.0, 3));
        mr.tick();
        check(far.count("click USE") == 0, "the nearest bobber is the one that counts (the other is 60 blocks away)");

        FakeHost norod = new FakeHost("1.16.5");
        norod.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("stick"));
        ticks(with(norod, new AutoFish()), 30);
        check(norod.actions.isEmpty(), "no rod in hand: no cast");

        FakeHost nocast = new FakeHost("1.16.5");
        nocast.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("fishing_rod"));
        ModuleManager mn = with(nocast, new AutoFish());
        set(mn, "autofish.cast", "false");
        ticks(mn, 30);
        check(nocast.actions.isEmpty(), "autofish.cast false: no cast");
    }

    // --- AutoBreed

    private static void autoBreed() {
        FakeHost host = new FakeHost("1.20.4");
        host.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("iron_sword", "", "", "", "wheat"));
        host.entities = list(animal(5, EntityKind.ANIMAL, 0, 64, 2, false, true, false), animal(6, EntityKind.ANIMAL, 1, 64, 2, false, true, false),
                animal(7, EntityKind.ANIMAL, 0, 64, 1.5, true, true, false), animal(8, EntityKind.ANIMAL, -1, 64, 2, false, false, false),
                animal(9, EntityKind.ANIMAL, 0, 64, 10, false, true, false), animal(10, EntityKind.MONSTER, 0, 64, 1, false, true, false));
        ModuleManager m = with(host, new AutoBreed());
        m.tick();
        check(host.did("slot 4") && host.count("useEntity") == 0, "takes the wheat: " + host.actions);
        m.tick();
        check(host.did("useEntity 5") && host.count("useEntity") == 1, "feeds the nearest cow");
        ticks(m, 9);
        check(host.count("useEntity") == 1, "autobreed.delay 10: not before");
        m.tick();
        check(host.did("useEntity 6") && host.count("useEntity") == 2, "then the next one: the first is on pause");
        ticks(m, 100);
        check(host.count("useEntity") == 2, "neither the calf, nor the animal that cannot, nor the one 10 blocks away, nor the monster; no cow retried: " + host.actions);
        check(host.did("slot 0") && host.player.selectedSlot == 0, "no one left to feed: the original slot is given back");
        ticks(m, 500);
        check(host.count("useEntity") > 2, "autobreed.cooldown 600 ticks elapsed: the cows are retried");

        FakeHost wrong = new FakeHost("1.20.4");
        wrong.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("iron_sword", "wheat"));
        wrong.entities = list(animal(5, EntityKind.ANIMAL, 0, 64, 2, false, true, false));
        ModuleManager mw = with(wrong, new AutoBreed());
        set(mw, "autobreed.item", "carrot");
        ticks(mw, 5);
        check(wrong.actions.isEmpty(), "autobreed.item carrot, only wheat in the hotbar: nothing");
        hold(wrong, 1, "carrot");
        ticks(mw, 2);
        check(wrong.did("useEntity 5"), "the carrot is there: it feeds");

        FakeHost fast = new FakeHost("1.20.4");
        fast.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("wheat"));
        fast.entities = list(animal(5, EntityKind.SHEEP, 0, 64, 2, false, true, false), animal(6, EntityKind.ANIMAL, 1, 64, 2, false, true, false));
        ModuleManager mq = with(fast, new AutoBreed());
        set(mq, "autobreed.delay", "1");
        ticks(mq, 2);
        check(fast.count("useEntity") == 2, "autobreed.delay 1: one animal per tick, a sheep counts");
    }

    // --- AutoShear

    private static void autoShear() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("iron_sword", "shears"));
        host.entities = list(animal(3, EntityKind.SHEEP, 0, 64, 2, false, false, true), animal(4, EntityKind.SHEEP, 1, 64, 2, false, false, false),
                animal(5, EntityKind.ANIMAL, 0, 64, 1, false, false, true), animal(6, EntityKind.SHEEP, 0, 64, 9, false, false, true));
        ModuleManager m = with(host, new AutoShear());
        m.tick();
        check(host.did("slot 1") && host.count("useEntity") == 0, "takes the shears");
        m.tick();
        check(host.did("useEntity 3") && host.count("useEntity") == 1, "shears the nearest shearable sheep");
        ticks(m, 15);
        check(host.count("useEntity") == 1, "neither the sheared sheep, nor the cow, nor the sheep 9 blocks away; the same sheep is not retried before 20 ticks");
        ticks(m, 10);
        check(host.count("useEntity") == 2, "autoshear.cooldown 20 ticks elapsed: retried while it is shearable");

        FakeHost none = new FakeHost("1.16.5");
        none.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar("iron_sword"));
        none.entities = list(animal(3, EntityKind.SHEEP, 0, 64, 2, false, false, true));
        ticks(with(none, new AutoShear()), 5);
        check(none.actions.isEmpty(), "no shears: nothing");
    }

    // --- ChestOrganizer

    private static void chestOrganizer() {
        FakeHost host = new FakeHost("1.20.4");
        host.simulateClicks = true;
        host.container = chest("Chest", 27, "stone", "dirt", "", "cobblestone", "dirt", "stone", "", "apple");
        List<String> before = stacks(host.container);
        ModuleManager m = with(host, new ChestOrganizer());
        for (int guard = 0; guard < 600 && !printed(host, "ChestOrganizer: sorted"); guard++) m.tick();
        check(printed(host, "ChestOrganizer: sorted"), "the sort finishes and says so");
        check(sortedOrder(host.container) && host.cursor.isEmpty(), "ids ascending then empty slots, empty cursor");
        check(stacks(host.container).equals(before), "no stack lost, none merged (two dirt stacks stay two): " + stacks(host.container) + " / " + before);
        int clicks = host.count("clickSlot");
        ticks(m, 50);
        check(host.count("clickSlot") == clicks && printedCount(host, "sorted") == 1, "done: no more clicks, a single line");

        FakeHost sorted = new FakeHost("1.20.4");
        sorted.simulateClicks = true;
        sorted.container = chest("Barrel", 27, "apple", "dirt", "stone");
        ticks(with(sorted, new ChestOrganizer()), 5);
        check(sorted.count("clickSlot") == 0 && printed(sorted, "ChestOrganizer: sorted"), "already sorted: no click, one line");

        FakeHost dup = new FakeHost("1.20.4");
        dup.simulateClicks = true;
        dup.container = chest("Chest", 27, "stone", "dirt", "dirt", "stone");
        ticks(with(dup, new ChestOrganizer()), 60);
        check(sortedOrder(dup.container) && dup.count("clickSlot") == 3, "duplicates: a single swap (3 clicks), the already well-placed stack is not picked up: " + dup.count("clickSlot"));

        FakeHost small = new FakeHost("1.20.4");
        small.simulateClicks = true;
        small.container = chest("Hopper", 5, "stone", "apple");
        ticks(with(small, new ChestOrganizer()), 20);
        check(small.actions.isEmpty() && small.printed.isEmpty(), "a hopper (5 slots) is not sorted");
        small.container = chest("Odd", 20, "stone", "apple");
        ticks(with(small, new ChestOrganizer()), 20);
        check(small.actions.isEmpty(), "nor a container whose size is not a multiple of 9");
        small.container = chest("Shop", 27, "stone", "apple");
        ticks(with(small, new ChestOrganizer()), 20);
        check(small.actions.isEmpty(), "nor a server menu drawn as a chest (title without chest, barrel or shulker)");

        String[] reversed = new String[54];
        for (int k = 0; k < 54; k++) reversed[k] = String.format("item%02d", 53 - k);
        FakeHost big = new FakeHost("1.20.4");
        big.simulateClicks = true;
        big.container = chest("Large Chest", 54, reversed);
        List<String> bigBefore = stacks(big.container);
        ModuleManager mb = with(big, new ChestOrganizer());
        set(mb, "chestorganizer.delay", "1");
        for (int guard = 0; guard < 3000 && !printed(big, "ChestOrganizer: sorted"); guard++) mb.tick();
        check(printed(big, "ChestOrganizer: sorted") && sortedOrder(big.container) && big.cursor.isEmpty(), "double chest upside down: sorted");
        check(stacks(big.container).equals(bigBefore), "54 stacks intact");
        check(big.count("clickSlot") <= 3 * 27 && big.count("clickSlot ") == big.count("clickSlot") && big.actions.size() == big.count("clickSlot"),
                "27 swaps of three clicks at most: " + big.count("clickSlot"));
        boolean pickupOnly = true;
        for (String a : big.actions) {
            if (!a.endsWith(" 0 PICKUP")) pickupOnly = false;
        }
        check(pickupOnly, "left pickup clicks only");

        FakeHost cut = new FakeHost("1.20.4");
        cut.simulateClicks = true;
        cut.container = chest("Chest", 27, "stone", "dirt", "", "cobblestone", "dirt", "stone", "", "apple", "bread", "arrow");
        ModuleManager mc = with(cut, new ChestOrganizer());
        set(mc, "chestorganizer.delay", "1");
        for (int guard = 0; guard < 100 && !(cut.count("clickSlot") >= 4 && cut.cursor.isEmpty()); guard++) mc.tick();
        ContainerView saved = cut.container;
        cut.container = null;
        ticks(mc, 3);
        cut.container = saved;
        for (int guard = 0; guard < 600 && !printed(cut, "ChestOrganizer: sorted"); guard++) mc.tick();
        check(sortedOrder(cut.container) && cut.cursor.isEmpty() && printedCount(cut, "sorted") == 1, "closed then reopened midway: restarts from what it sees and finishes");

        FakeHost deaf = new FakeHost("1.20.4");
        deaf.container = chest("Chest", 27, "stone", "dirt", "apple");
        ModuleManager md = with(deaf, new ChestOrganizer());
        set(md, "chestorganizer.delay", "1");
        ticks(md, 1500);
        check(printedCount(deaf, "giving up") == 1 && deaf.count("clickSlot") <= 3 * 81, "clicks with no effect: gives up after 3 swaps per slot, only once: " + deaf.count("clickSlot"));
        deaf.container = null;
        ticks(md, 2);
        deaf.container = chest("Chest", 27, "stone", "dirt", "apple");
        int deafClicks = deaf.count("clickSlot");
        ticks(md, 10);
        check(deaf.count("clickSlot") > deafClicks, "on reopening, it tries again");
    }

    // --- ShulkerUnload

    private static void shulkerUnload() {
        FakeHost host = new FakeHost("1.20.4");
        host.simulateClicks = true;
        ItemView[] items = new ItemView[27 + 36];
        Arrays.fill(items, ItemView.EMPTY);
        items[0] = new ItemView("diamond", 3);
        items[5] = new ItemView("apple", 2);
        items[9] = new ItemView("stone", 64);
        host.container = new ContainerView("Shulker Box", 27, items);
        ModuleManager m = with(host, new ShulkerUnload());
        m.tick();
        check(host.did("clickSlot 0 0 QUICK_MOVE") && host.count("clickSlot") == 1, "moves the first stack with a quick click");
        m.tick();
        check(host.count("clickSlot") == 1, "shulkerunload.delay 2: one tick of pause");
        ticks(m, 10);
        check(host.did("clickSlot 5 0 QUICK_MOVE") && host.did("clickSlot 9 0 QUICK_MOVE") && host.count("clickSlot") == 3, "then the other two, in slot order: " + host.actions);
        boolean empty = true;
        for (int i = 0; i < 27; i++) {
            if (!host.container.slot(i).isEmpty()) empty = false;
        }
        check(empty && !host.container.slot(27).isEmpty(), "the box is empty, the inventory received the stacks");
        ticks(m, 20);
        check(host.count("clickSlot") == 3, "empty: no more clicks");

        FakeHost named = new FakeHost("1.20.4");
        named.simulateClicks = true;
        ItemView[] one = new ItemView[27 + 36];
        Arrays.fill(one, ItemView.EMPTY);
        one[2] = new ItemView("stone", 1);
        named.container = new ContainerView("Chest", 27, one);
        ModuleManager mn = with(named, new ShulkerUnload());
        ticks(mn, 5);
        check(named.count("clickSlot") == 0, "a chest is not a shulker box");
        set(mn, "shulkerunload.title", "chest");
        ticks(mn, 3);
        check(named.count("clickSlot") == 1, "shulkerunload.title: the title is configurable");
        named.container = new ContainerView("Boîte de SHULKER grise", 27, one);
        named.simulateClicks = false;
        set(mn, "shulkerunload.title", "shulker");
        mn.tick();   // clicks no longer change anything: a single tick, otherwise the stack would be picked up again
        check(named.count("clickSlot") == 2, "the title is read case-insensitively, surrounding accents included");

        FakeHost full = new FakeHost("1.20.4");
        full.simulateClicks = true;
        ItemView[] crowded = new ItemView[27 + 36];
        Arrays.fill(crowded, new ItemView("cobblestone", 64));
        crowded[3] = new ItemView("diamond", 1);
        full.container = new ContainerView("Shulker Box", 27, crowded);
        ModuleManager mf = with(full, new ShulkerUnload());
        ticks(mf, 300);
        check(full.count("clickSlot") == 54 && printedCount(full, "inventory full") == 1, "full inventory: gives up after two passes, a single line: " + full.count("clickSlot"));
        full.container = null;
        ticks(mf, 2);
        full.container = new ContainerView("Shulker Box", 27, crowded);
        ticks(mf, 10);
        check(full.count("clickSlot") > 54, "reopening: it starts again");

        FakeHost old = new FakeHost("1.8.9");
        ModuleManager mo = ModuleCheck.manager(old);
        mo.register(new ShulkerUnload());
        String why = mo.enable("ShulkerUnload");
        check(why != null && why.startsWith("out of range (1.11"), "refused on 1.8.9: " + why);
        check(ModuleCheck.manager(new FakeHost("1.16.1")).enable("ShulkerUnload") != null, "(without the registered module: unknown)");
        FakeHost ok = new FakeHost("1.16.1");
        ModuleManager mk = ModuleCheck.manager(ok);
        mk.register(new ShulkerUnload());
        check(mk.enable("ShulkerUnload") == null, "accepted from 1.16.1");
    }

    // --- XpFarmLoop

    private static void xpFarmLoop() {
        FakeHost host = new FakeHost("1.20.4");
        host.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar());
        host.entities = list(FakeHost.entity(4, EntityKind.MONSTER, 0, 64, 2), FakeHost.entity(5, EntityKind.PLAYER, 1, 64, 1), FakeHost.entity(6, EntityKind.ANIMAL, 0, 64, 1),
                FakeHost.entity(7, EntityKind.MONSTER, 0, 64, 8));
        ModuleManager m = with(host, new XpFarmLoop());
        ticks(m, 25);
        check(host.count("attack") == 3 && host.count("attack 4") == 3, "one hit on the 1st, 13th and 25th tick (delay 12), on the monster in range only: " + host.actions);
        check(host.player.health == 20 && m.find("XpFarmLoop").isEnabled(), "(full health: runs)");
        host.player = me(0, 64, 0, 0, 20, 6.0, FakeHost.hotbar());
        m.tick();
        check(!m.find("XpFarmLoop").isEnabled() && printed(host, "XpFarmLoop: stopped (low health)") && host.count("attack") == 3, "health 6: stop, one line, no hit");
        check(m.enable("XpFarmLoop") == null, "re-enabled");
        m.tick();
        check(!m.find("XpFarmLoop").isEnabled() && printedCount(host, "low health") == 2, "health still low: stops again");

        FakeHost timed = new FakeHost("1.20.4");
        timed.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar());
        ModuleManager mt = with(timed, new XpFarmLoop());
        set(mt, "xpfarmloop.minutes", "1");
        ticks(mt, 1199);
        check(mt.find("XpFarmLoop").isEnabled(), "1199 ticks: still running");
        mt.tick();
        check(!mt.find("XpFarmLoop").isEnabled() && printed(timed, "XpFarmLoop: stopped (maximum duration)"), "1200 ticks: maximum duration");

        FakeHost dead = new FakeHost("1.20.4");
        dead.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar());
        dead.entities = list(new EntityView(4, EntityKind.MONSTER, new Vec3(0, 64, 2), Vec3.ZERO, 0.6, 1.8, 0, 0, false, false, false, "mort"));
        ticks(with(dead, new XpFarmLoop()), 5);
        check(dead.count("attack") == 0, "a dead monster is not hit");
        FakeHost near = new FakeHost("1.20.4");
        near.player = me(0, 64, 0, 0, 20, 20, FakeHost.hotbar());
        near.entities = list(FakeHost.entity(4, EntityKind.MONSTER, 0, 64, 2));
        ModuleManager mn = with(near, new XpFarmLoop());
        set(mn, "xpfarmloop.range", "1.5");
        ticks(mn, 5);
        check(near.count("attack") == 0, "xpfarmloop.range 1.5: the monster 2 blocks away is too far");
        set(mn, "xpfarmloop.delay", "1");
        set(mn, "xpfarmloop.range", "3");
        ticks(mn, 3);
        check(near.count("attack") == 3, "xpfarmloop.delay 1: one hit per tick");
        near.inWorld = false;
        ticks(mn, 5);
        check(near.count("attack") == 3, "outside a game: nothing");
    }

    // --- ranges

    private static void registry() {
        String[] everywhere = {"AutoFarm", "AutoReplant", "AutoTool", "AutoEat", "AutoFish", "AutoBreed", "AutoShear", "ChestOrganizer", "XpFarmLoop"};
        for (String v : ModuleCheck.MATRIX) {
            for (boolean inWorld : new boolean[] {false, true}) {
                FakeHost host = new FakeHost(v);
                host.inWorld = inWorld;
                ModuleManager m = ModuleCheck.manager(host);
                for (Module module : Modules.create()) m.register(module);
                ModuleManager.SelfTest t = m.selfTest();
                ticks(m, 10);
                m.render2D(new RecordingRenderer());
                String line = t.finish(true);
                String where = v + (inWorld ? " in game" : " outside a game") + " : ";
                int from = line.indexOf("enabled=[") + "enabled=[".length();
                List<String> enabled = Arrays.asList(line.substring(from, line.indexOf(']', from)).split(", "));
                boolean legacy = v.equals("1.8.9");
                check(line.contains("ShulkerUnload:range") == legacy && enabled.contains("ShulkerUnload") == !legacy, where + "ShulkerUnload refused on 1.8.9 only: " + line);
                for (String name : everywhere) check(enabled.contains(name), where + name + " active: " + line);
                check(line.contains("errors=0 ticked=yes ok"), where + line);
            }
        }
    }
}
