package skidded.core;

import static skidded.core.CoreCheck.check;
import static skidded.core.CoreCheck.near;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import skidded.core.math.BlockPos;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.module.BlockView;
import skidded.core.module.Dimension;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.McVersion;
import skidded.core.module.Modules;
import skidded.core.module.PlayerView;
import skidded.core.module.speedrun.AutoReset;
import skidded.core.module.speedrun.BastionLocator;
import skidded.core.module.speedrun.PearlPhase;
import skidded.core.module.speedrun.PortalCalculator;
import skidded.core.module.speedrun.SetSeed;
import skidded.core.module.speedrun.StrongholdFinder;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;

/** Checks for the Speedrun modules: calculations against known values, behaviour against a test world, safety out of game. */
final class SpeedrunCheck {
    private SpeedrunCheck() {
    }

    static void run() {
        seed();
        stronghold();
        bastion();
        portal();
        pearl();
        reset();
        registry();
    }

    // --- helpers

    static void chat(ModuleManager m, String text) {
        m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket(text)));
    }

    static void ticks(ModuleManager m, int n) {
        for (int i = 0; i < n; i++) m.tick();
    }

    static PlayerView view(double x, double y, double z, double yaw, double pitch, Vec3 velocity, boolean onGround, double health, Dimension dimension) {
        return new PlayerView(new Vec3(x, y, z), Rotation.of(yaw, pitch), velocity, onGround, false, false, false, health, 20, 1.62, 0, dimension,
                FakeHost.hotbar());
    }

    static String last(FakeHost host) {
        return host.printed.isEmpty() ? "" : host.printed.get(host.printed.size() - 1);
    }

    static boolean printed(FakeHost host, String part) {
        for (String s : host.printed) {
            if (s.contains(part)) return true;
        }
        return false;
    }

    static ModuleManager with(FakeHost host, Module module) {
        ModuleManager m = ModuleCheck.manager(host);
        m.register(module);
        check(m.enable(module.name()) == null, module.name() + " enables on " + host.version);
        return m;
    }

    // --- SetSeed

    private static void seed() {
        check(SetSeed.parseSeed("0") == 0L && SetSeed.parseSeed("  12 ") == 12L && SetSeed.parseSeed("-7") == -7L, "numeric seed");
        check(SetSeed.parseSeed("hello") == "hello".hashCode() && SetSeed.parseSeed("12abc") == "12abc".hashCode(), "text seed: Java hash, like the game");
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = ModuleCheck.manager(host);
        m.register(new SetSeed());
        chat(m, "Seed: [123456789]");
        check(m.seed() == null, "module inactive: the seed is not read");
        check(m.enable("SetSeed") == null, "SetSeed enables");
        chat(m, "Seed: [123456789]");
        check(m.seed() != null && m.seed() == 123456789L, "seed read from the 1.13+ reply");
        chat(m, "Seed: [-4172144997902289642]");
        check(m.seed() == -4172144997902289642L, "negative 19-digit seed");
        chat(m, "Seed: 42");
        check(m.seed() == 42L, "1.8.9 form, without brackets");
        chat(m, "<Bob> Seed: [7]");
        chat(m, "Seed: [9999999999999999999]");
        chat(m, "Seed: [99999999999999999999]");
        chat(m, "Seed: abc");
        m.bus().post(new PacketEvent(PacketEvent.Direction.OUTBOUND, new ChatPacket("Seed: [5]")));
        check(m.seed() == 42L, "player, long overflow, text and outbound line: the seed does not change");
        m.command(".seed");
        check(last(host).equals("seed: 42"), last(host));
        m.command(".seed 1234");
        check(m.seed() == 1234L, ".seed n");
        m.command(".seed hello world");
        check(m.seed() == "hello world".hashCode(), ".seed text");
        m.command(".seed clear");
        m.command(".seed");
        check(m.seed() == null && last(host).startsWith("unknown seed"), "clear");
        m.setSeed(5L);
        host.inWorld = false;
        ticks(m, 59);
        check(m.seed() != null, "59 ticks out of game: the seed stays (dimension change)");
        ticks(m, 1);
        check(m.seed() == null, "60 ticks out of game: the seed is forgotten");
        m.setSeed(6L);
        ticks(m, 100);
        check(m.seed() != null && m.seed() == 6L, "forgetting happens once per absence: a seed set afterwards stays");
        m.setSeed(8L);
        host.inWorld = true;
        ticks(m, 100);
        check(m.seed() != null && m.seed() == 8L, "in game: the seed stays");
    }

    // --- StrongholdFinder

    private static double[] line(double ox, double oz, double tx, double tz) {
        double len = Math.hypot(tx - ox, tz - oz);
        return new double[] {ox, oz, (tx - ox) / len, (tz - oz) / len};
    }

    private static void fly(FakeHost host, ModuleManager m, int id, double ox, double oz, double tx, double tz, int ticks) {
        double[] l = line(ox, oz, tx, tz);
        for (int k = 0; k <= ticks; k++) {
            host.entities = new ArrayList<EntityView>(Arrays.asList(FakeHost.entity(id, EntityKind.EYE_OF_ENDER, ox + l[2] * 0.5 * k, 65, oz + l[3] * 0.5 * k)));
            m.tick();
        }
        host.entities = new ArrayList<EntityView>();
        m.tick();
    }

    private static void stronghold() {
        List<double[]> two = new ArrayList<double[]>();
        two.add(line(0, 0, 1500, -1100));
        two.add(line(400, 300, 1500, -1100));
        Vec3 p = StrongholdFinder.intersect(two);
        check(p != null, "two lines that cross");
        near(1500, p.x, "intersection x");
        near(-1100, p.z, "intersection z");
        check(StrongholdFinder.intersect(two.subList(0, 1)) == null, "a single line: no point");
        List<double[]> three = new ArrayList<double[]>(two);
        three.add(line(-300, 900, 1503, -1097));
        Vec3 q = StrongholdFinder.intersect(three);
        check(q != null && Math.hypot(q.x - 1500, q.z + 1100) < 5, "three lines, the third slightly off: least squares");
        List<double[]> parallel = new ArrayList<double[]>();
        parallel.add(new double[] {0, 0, 0, 1});
        parallel.add(new double[] {200, 0, 0, 1});
        check(StrongholdFinder.intersect(parallel) == null, "parallel lines");
        List<double[]> behind = new ArrayList<double[]>();
        behind.add(new double[] {0, 0, 1, 0});
        behind.add(new double[] {10, 10, 0, 1});
        check(StrongholdFinder.intersect(behind) == null, "crossing behind a throw");
        check(StrongholdFinder.ring(2000, false) == 1 && StrongholdFinder.ring(5000, false) == 2 && StrongholdFinder.ring(3500, false) == 0 && StrongholdFinder.ring(1000, false) == 0, "rings");
        check(StrongholdFinder.ring(900, true) == 1 && StrongholdFinder.ring(2000, true) == 0, "1.8.9: three strongholds between 640 and 1152 blocks");

        FakeHost host = new FakeHost("1.20.4");
        host.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        ModuleManager m = with(host, new StrongholdFinder());
        StrongholdFinder finder = (StrongholdFinder) m.find("StrongholdFinder");
        m.command(".stronghold");
        check(last(host).startsWith("no throws"), last(host));
        fly(host, m, 7, 0, 0, 1500, -1100, 40);
        check(finder.estimate() == null && printed(host, "1 throw: heading "), "one throw: only a heading");
        fly(host, m, 8, 400, 300, 1500, -1100, 40);
        check(finder.estimate() != null, "two throws: one point");
        check(Math.abs(finder.estimate().x - 1500) < 0.5 && Math.abs(finder.estimate().z + 1100) < 0.5, "point found: " + finder.estimate());
        check(printed(host, "stronghold near x=1500 z=-1100 (chunk 93, -69), 2 throws, ring 1"), last(host));
        RecordingRenderer r = new RecordingRenderer();
        m.render2D(r);
        check(r.drew("Stronghold x=1500 z=-1100"), "HUD : " + r.texts);
        m.config().find("strongholdfinder.hud").deserialize("false");
        r = new RecordingRenderer();
        m.render2D(r);
        check(r.texts.isEmpty(), "HUD off");
        m.command(".stronghold clear");
        check(finder.estimate() == null, "clear");
        host.printed.clear();
        fly(host, m, 9, 0, 0, 0, 2, 2);
        check(printed(host, "throw too short"), "1-block throw: ignored");
        host.printed.clear();
        fly(host, m, 10, 0, 0, 0, 900, 40);
        fly(host, m, 11, 200, 0, 200, 900, 40);
        check(finder.estimate() == null && printed(host, "parallel"), "two parallel throws");
        host.inWorld = false;
        ticks(m, 59);
        check(m.command(".stronghold") && !printed(host, "no throws"), "59 ticks out of game: the throws stay");
        ticks(m, 1);
        m.command(".stronghold");
        check(last(host).startsWith("no throws"), "60 ticks out of game: throws forgotten");
    }

    // --- BastionLocator: values drawn from the game's WorldgenRandom (1.16.1, 1.16.5, 1.20.4, 1.21.11); columns: seed, region x, z, chunk x, z, 3rd draw, reseeded draw

    private static final long[][] GOLDEN = {
        {0L, 0, 0, 15, 2, 0, 1}, {0L, 1, 0, 46, 9, 4, 0}, {0L, -1, -1, -27, -10, 1, 3}, {0L, 3, -5, 102, -132, 0, 1}, {0L, -7, 12, -183, 344, 3, 2},
        {-4172144997902289642L, 0, 0, 14, 0, 4, 3}, {-4172144997902289642L, 1, 0, 37, 16, 2, 0}, {-4172144997902289642L, -1, -1, -25, -5, 2, 0},
        {-4172144997902289642L, 3, -5, 91, -125, 4, 2}, {-4172144997902289642L, -7, 12, -187, 341, 2, 0},
        {8675309L, 0, 0, 17, 12, 3, 1}, {8675309L, 1, 0, 33, 17, 2, 1}, {8675309L, -1, -1, -7, -14, 2, 4}, {8675309L, 3, -5, 93, -124, 4, 2},
        {8675309L, -7, 12, -177, 331, 4, 0},
    };

    private static void bastion() {
        int differing = 0;
        for (long[] row : GOLDEN) {
            BastionLocator.Candidate oldRule = BastionLocator.candidate(row[0], (int) row[1], (int) row[2], false);
            BastionLocator.Candidate newRule = BastionLocator.candidate(row[0], (int) row[1], (int) row[2], true);
            String where = "seed " + row[0] + " region " + row[1] + "," + row[2];
            check(oldRule.chunkX == row[3] && oldRule.chunkZ == row[4] && newRule.chunkX == row[3] && newRule.chunkZ == row[4], where + ": chunk");
            check(oldRule.bastion == (row[5] >= 2), where + ": type, 1.16 rule");
            check(newRule.bastion == (row[6] >= 2), where + ": type, 1.18.2+ rule");
            if (oldRule.bastion != newRule.bastion) differing++;
        }
        check(differing > 0, "the value set separates the two rules (" + differing + " regions)");
        List<BastionLocator.Candidate> all = BastionLocator.nearest(123456789L, 0, 0, true, true);
        List<BastionLocator.Candidate> bastions = BastionLocator.nearest(123456789L, 0, 0, true, false);
        check(all.size() == 49 && !bastions.isEmpty() && bastions.size() < 49, "49 regions, the bastions are a subset: " + bastions.size());
        for (BastionLocator.Candidate c : bastions) check(c.bastion, "bastion filter");
        for (int i = 1; i < all.size(); i++) {
            check(Math.hypot(all.get(i - 1).blockX() + 8, all.get(i - 1).blockZ() + 8) <= Math.hypot(all.get(i).blockX() + 8, all.get(i).blockZ() + 8) + 1e-9, "sort by distance");
        }

        for (String v : new String[] {"1.16.1", "1.16.5", "1.20.4", "1.21.11"}) {
            FakeHost host = new FakeHost(v);
            host.player = view(8000, 64, -4000, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
            ModuleManager m = with(host, new BastionLocator());
            m.command(".bastion");
            check(last(host).startsWith("unknown seed"), v + ": no seed");
            m.setSeed(123456789L);
            host.printed.clear();
            m.command(".bastion");
            boolean chunkRoll = McVersion.parse(v).isAtLeast(McVersion.parse("1.18.2"));
            BastionLocator.Candidate first = BastionLocator.nearest(123456789L, 1000, -500, chunkRoll, false).get(0);
            check(host.printed.size() == 4 && host.printed.get(0).startsWith("bastion nether x=" + first.blockX() + " z=" + first.blockZ() + " (overworld x="
                    + first.blockX() * 8 + " z=" + first.blockZ() * 8 + ")"), v + ": " + host.printed);
            m.config().find("bastionlocator.count").deserialize("1");
            host.printed.clear();
            m.command(".bastion");
            check(host.printed.size() == 2, v + ": bastionlocator.count");
            host.player = view(8000, 64, -4000, 0, 0, Vec3.ZERO, true, 20, Dimension.END);
            m.command(".bastion");
            check(last(host).startsWith("use in game"), v + ": in the End");
        }
        ModuleManager legacy = ModuleCheck.manager(new FakeHost("1.8.9"));
        legacy.register(new BastionLocator());
        String refusal = legacy.enable("BastionLocator");
        check(refusal != null && refusal.startsWith("out of range (1.16.1.., version 1.8.9)"), "1.8.9: " + refusal);
    }

    // --- PortalCalculator

    private static void portal() {
        near(100, PortalCalculator.toNether(800), "800 -> 100");
        near(-0.625, PortalCalculator.toNether(-5), "-5 -> -0.625");
        near(800, PortalCalculator.toOverworld(100), "100 -> 800");
        near(PortalCalculator.LIMIT, PortalCalculator.toOverworld(5000000), "upper bound");
        near(-PortalCalculator.LIMIT, PortalCalculator.toNether(-1.0E9), "lower bound");
        for (String v : ModuleCheck.MATRIX) {
            McVersion version = McVersion.parse(v);
            boolean narrow = !v.equals("1.8.9") && !v.equals("1.16.1");
            check(PortalCalculator.searchRadius(version, true) == (narrow ? 16 : 128), v + ": radius toward the Nether");
            check(PortalCalculator.searchRadius(version, false) == 128, v + ": radius toward the Overworld");
        }
        FakeHost host = new FakeHost("1.16.5");
        host.player = view(800, 70, -1600, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        ModuleManager m = with(host, new PortalCalculator());
        m.command(".portal");
        check(host.printed.get(0).equals("overworld (800, -1600) -> nether (100, -200)") && host.printed.get(1).contains("+-16 blocks"), host.printed.toString());
        host.printed.clear();
        m.command(".portal 100 -200");
        check(host.printed.get(0).equals("overworld (100, -200) -> nether (12, -25)"), host.printed.toString());
        host.printed.clear();
        host.player = view(100, 70, -200, 0, 0, Vec3.ZERO, true, 20, Dimension.NETHER);
        m.command(".portal");
        check(host.printed.get(0).equals("nether (100, -200) -> overworld (800, -1600)") && host.printed.get(1).contains("+-128 blocks"), host.printed.toString());
        m.command(".portal x z");
        check(last(host).startsWith("usage"), "invalid coordinates");
        m.command(".portal NaN 5");
        check(last(host).startsWith("usage"), "NaN coordinate: usage");
        m.command(".portal 5 -Infinity");
        check(last(host).startsWith("usage"), "infinite coordinate: usage");
        host.player = view(0, 70, 0, 0, 0, Vec3.ZERO, true, 20, Dimension.END);
        m.command(".portal");
        check(last(host).startsWith("use in the"), "in the End");
        FakeHost old = new FakeHost("1.16.1");
        old.player = view(80, 70, 80, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        ModuleManager mo = with(old, new PortalCalculator());
        mo.command(".portal");
        check(old.printed.get(1).contains("+-128 blocks"), "1.16.1: 128 toward the Nether");
    }

    // --- PearlPhase : the simulated flight is checked against the closed form of the recurrence v' = 0.99 v - 0.03

    private static double yAfter(double y0, double v0, int n) {
        return y0 + (v0 + 3) * (1 - Math.pow(0.99, n)) / 0.01 - 3 * n;
    }

    private static double xAfter(double x0, double v0, int n) {
        return x0 + v0 * (1 - Math.pow(0.99, n)) / 0.01;
    }

    private static void pearl() {
        check(BlockView.passable("air") && BlockView.passable("minecraft:air") && BlockView.passable("tallgrass") && BlockView.passable("water") && !BlockView.passable("stone"),
                "passable blocks");
        FakeHost host = new FakeHost("1.16.5");
        host.floor = 60;
        int n = 1;
        while (yAfter(100, 0, n) >= 61) n++;
        PearlPhase.Landing l = PearlPhase.predict(host, new Vec3(0.5, 100, 0.5), new Vec3(1.5, 0, 0), 400);
        check(l.known && l.ticks == n, "landing tick " + l.ticks + " expected " + n);
        check(l.pos.x >= xAfter(0.5, 1.5, n - 1) - 1e-9 && l.pos.x <= xAfter(0.5, 1.5, n) + 1e-9 && l.pos.y >= 61, "landing point " + l.pos);
        PearlPhase.Landing late = PearlPhase.predict(host, new Vec3(0.5, 100, 0.5), new Vec3(1.5, 0, 0), 400, true);
        check(late.known && late.ticks <= l.ticks && late.pos.x < l.pos.x, "1.21.2+: drag before the move, shorter throw (" + late.pos + " vs " + l.pos + ")");
        // throw upward: the closed form also gives the apex
        PearlPhase.Landing up = PearlPhase.predict(host, new Vec3(0.5, 65, 0.5), new Vec3(0, 1.5, 0), 400);
        int m = 1;
        while (yAfter(65, 1.5, m) >= 61) m++;
        check(up.known && up.ticks == m, "pearl thrown upward: " + up.ticks + " expected " + m);
        // water slows the fall
        for (int y = 70; y < 80; y++) host.blocks.put(new BlockPos(0, y, 0), new BlockView("water", 0));
        PearlPhase.Landing wet = PearlPhase.predict(host, new Vec3(0.5, 100, 0.5), Vec3.ZERO, 400);
        PearlPhase.Landing dry = PearlPhase.predict(host, new Vec3(5.5, 100, 5.5), Vec3.ZERO, 400);
        check(wet.known && dry.known && wet.ticks > dry.ticks, "water: " + wet.ticks + " ticks versus " + dry.ticks);
        // unknown chunk, then void
        FakeHost blank = new FakeHost("1.16.5");
        PearlPhase.Landing unknown = PearlPhase.predict(blank, new Vec3(0, 100, 0), new Vec3(1, 0, 0), 400);
        check(!unknown.known && unknown.ticks == 1, "unloaded chunk");
        FakeHost deep = new FakeHost("1.16.5");
        deep.floor = -1000;
        check(!PearlPhase.predict(deep, new Vec3(0, 10, 0), new Vec3(0, 0, 0), 400).known, "void: pearl lost");

        // command: throw now; the player's momentum only counts since 1.9
        for (String v : new String[] {"1.8.9", "1.16.5"}) {
            FakeHost h = new FakeHost(v);
            h.floor = 60;
            h.player = view(0, 64, 0, 0, 0, new Vec3(0.5, 0, 0), true, 20, Dimension.OVERWORLD);
            ModuleManager mm = with(h, new PearlPhase());
            mm.command(".pearl");
            boolean sideways = !last(h).contains("x=0 ");
            check(last(h).startsWith("pearl thrown now: lands near") && sideways == !v.equals("1.8.9"), v + ": " + last(h));
        }

        // pearl in flight: tracked if it leaves the player's hand, not if it is far away; speed measured if the host does not provide it
        FakeHost f = new FakeHost("1.20.4");
        f.floor = 60;
        f.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        ModuleManager mm = with(f, new PearlPhase());
        f.entities = new ArrayList<EntityView>(Arrays.asList(new EntityView(5, EntityKind.ENDER_PEARL, new Vec3(0, 65.5, 1), new Vec3(0, 1.0, 1.4), 0.25, 0.25, 1, 0,
                false, false, false, "pearl")));
        mm.tick();
        RecordingRenderer r = new RecordingRenderer();
        mm.render2D(r);
        check(r.drew("Pearl rising: lands near"), "pearl in flight: " + r.texts);
        f.entities = new ArrayList<EntityView>();
        mm.tick();
        r = new RecordingRenderer();
        mm.render2D(r);
        check(r.texts.isEmpty(), "pearl gone: no more display");
        f.entities = new ArrayList<EntityView>(Arrays.asList(new EntityView(6, EntityKind.ENDER_PEARL, new Vec3(30, 80, 30), new Vec3(0, 0, 1), 0.25, 0.25, 1, 0,
                false, false, false, "pearl")));
        mm.tick();
        r = new RecordingRenderer();
        mm.render2D(r);
        check(r.texts.isEmpty(), "another player's pearl: ignored");
        f.entities = new ArrayList<EntityView>(Arrays.asList(FakeHost.entity(7, EntityKind.ENDER_PEARL, 0, 65.5, 1)));
        mm.tick();
        r = new RecordingRenderer();
        mm.render2D(r);
        check(r.texts.isEmpty(), "speed unknown on the first tick");
        f.entities = new ArrayList<EntityView>(Arrays.asList(FakeHost.entity(7, EntityKind.ENDER_PEARL, 0, 66.0, 2.4)));
        mm.tick();
        r = new RecordingRenderer();
        mm.render2D(r);
        check(r.drew("Pearl rising: lands near"), "measured speed: " + r.texts);
    }

    // --- AutoReset

    private static void reset() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        ModuleManager m = with(host, new AutoReset());
        ticks(m, 400);
        check(!host.did("reset"), "no trigger: never");
        m.command(".reset 2");
        ticks(m, 39);
        check(!host.did("reset") && printed(host, "reset in 2 s"), "2 s countdown: nothing before tick 40");
        check(printed(host, "reset in 1 s"), "countdown shown");
        ticks(m, 1);
        check(host.count("reset") == 1, "reset at tick 40");
        ticks(m, 50);
        check(host.count("reset") == 1, "a single call until the game is left");
        host.player = null;
        ticks(m, 1);
        host.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        m.command(".reset cancel");
        m.command(".reset 1");
        m.command(".reset cancel");
        ticks(m, 100);
        check(host.count("reset") == 1 && printed(host, "reset cancelled"), "cancel");
        m.command(".reset 0");
        ticks(m, 1);
        check(host.count("reset") == 2, ".reset 0: on the next tick");
        m.command(".reset x");
        check(last(host).startsWith("usage"), "invalid argument");
        host.player = null;
        ticks(m, 1);
        host.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        m.config().find("autoreset.timer").deserialize("5");
        ticks(m, 99);
        check(host.count("reset") == 2, "5 s timer: not before 100 ticks");
        ticks(m, 1);
        check(host.count("reset") == 3 && printed(host, "timer"), "5 s timer");
        host.player = null;
        ticks(m, 1);
        m.config().find("autoreset.timer").deserialize("0");
        m.config().find("autoreset.health").deserialize("6");
        host.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 10, Dimension.OVERWORLD);
        ticks(m, 5);
        check(host.count("reset") == 3, "health 10 > 6: nothing");
        host.player = view(0, 64, 0, 0, 0, Vec3.ZERO, true, 6, Dimension.OVERWORLD);
        ticks(m, 1);
        check(host.count("reset") == 4 && printed(host, "low health"), "health 6 <= 6");
        FakeHost out = new FakeHost("1.8.9");
        out.inWorld = false;
        ModuleManager mo = with(out, new AutoReset());
        mo.command(".reset 0");
        ticks(mo, 5);
        check(!out.did("reset"), "out of game: never");
    }

    // --- the registry: declared ranges, and no module crashes out of game or in an empty world (the smoke test requires it on the real game)

    private static void registry() {
        List<Module> all = Modules.create();
        List<String> names = new ArrayList<String>();
        for (Module module : all) {
            check(!names.contains(module.name()) && module.getClass().isAnnotationPresent(skidded.core.module.Supported.class), "unique name and range: " + module.name());
            names.add(module.name());
        }
        for (String v : ModuleCheck.MATRIX) {
            for (boolean inWorld : new boolean[] {false, true}) {
                FakeHost host = new FakeHost(v);
                host.inWorld = inWorld;
                ModuleManager m = ModuleCheck.manager(host);
                for (Module module : Modules.create()) m.register(module);
                ModuleManager.SelfTest t = m.selfTest();
                ticks(m, 10);
                RecordingRenderer r = new RecordingRenderer();
                m.render2D(r);
                String line = t.finish(true);
                check(line.contains("errors=0 ticked=yes ok"), v + (inWorld ? " in game" : " out of game") + ": " + line);
                check(v.equals("1.8.9") == line.contains("BastionLocator:range"), v + ": BastionLocator out of range in 1.8.9 only: " + line);
                check(line.contains("SetSeed") && line.contains("StrongholdFinder") && line.contains("PortalCalculator") && line.contains("PearlPhase") && line.contains("AutoReset"),
                        v + ": Speedrun modules enabled: " + line);
            }
        }
    }
}
