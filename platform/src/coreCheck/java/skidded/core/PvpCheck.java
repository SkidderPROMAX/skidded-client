package skidded.core;

import static skidded.core.CoreCheck.check;
import static skidded.core.CoreCheck.near;
import static skidded.core.SpeedrunCheck.ticks;
import static skidded.core.SpeedrunCheck.with;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import skidded.core.math.BlockPos;
import skidded.core.math.Boxes;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.module.AttackEvent;
import skidded.core.module.BlockView;
import skidded.core.module.Capability;
import skidded.core.module.Dimension;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.ItemView;
import skidded.core.module.Key;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Modules;
import skidded.core.module.PlayerView;
import skidded.core.module.Targets;
import skidded.core.module.pvp.AimAssist;
import skidded.core.module.pvp.AutoClicker;
import skidded.core.module.pvp.BlockHit;
import skidded.core.module.pvp.CritAura;
import skidded.core.module.pvp.HitSelect;
import skidded.core.module.pvp.LagCompensation;
import skidded.core.module.pvp.Reach;
import skidded.core.module.pvp.STap;
import skidded.core.module.pvp.SwordBlock;
import skidded.core.module.pvp.Velocity;
import skidded.core.module.pvp.WTap;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;
import skidded.core.net.VelocityPacket;

/** Checks for the PvP modules: aiming geometry, then each module against a test world, then their ranges. */
final class PvpCheck {
    private PvpCheck() {
    }

    static void run() {
        geometry();
        reach();
        velocity();
        autoClicker();
        critAura();
        hitSelect();
        taps();
        swords();
        aimAssist();
        lagCompensation();
        registry();
    }

    // --- helpers

    static PlayerView body(double x, double y, double z, double yaw, double pitch, Vec3 velocity, boolean onGround, boolean inWater, boolean sprinting, ItemView[] hotbar) {
        return new PlayerView(new Vec3(x, y, z), Rotation.of(yaw, pitch), velocity, onGround, inWater, sprinting, false, 20, 20, 1.62, 0, Dimension.OVERWORLD, hotbar);
    }

    static EntityView foe(int id, EntityKind kind, double x, double y, double z, int hurtTime) {
        return new EntityView(id, kind, new Vec3(x, y, z), Vec3.ZERO, 0.6, 1.8, 20, hurtTime, false, false, false, "e" + id);
    }

    static List<EntityView> list(EntityView... entities) {
        return new ArrayList<EntityView>(Arrays.asList(entities));
    }

    static void set(ModuleManager m, String key, String value) {
        check(m.config().find(key).deserialize(value), "setting " + key + " = " + value);
    }

    // --- Boxes and Targets

    private static void geometry() {
        Vec3 o = Vec3.ZERO;
        Vec3 d = new Vec3(0, 0, 1);
        near(5, Boxes.rayHit(o, d, new Vec3(-1, -1, 5), new Vec3(1, 1, 7)), "box ahead");
        check(Boxes.rayHit(o, d, new Vec3(3, -1, 5), new Vec3(5, 1, 7)) < 0, "box to the side");
        near(0, Boxes.rayHit(o, d, new Vec3(-1, -1, -1), new Vec3(1, 1, 1)), "origin inside the box");
        check(Boxes.rayHit(o, d, new Vec3(-1, -1, -7), new Vec3(1, 1, -5)) < 0, "box behind");
        near(4 * Math.sqrt(2), Boxes.rayHit(o, new Vec3(1, 0, 1).normalize(), new Vec3(4, -1, 4), new Vec3(6, 1, 6)), "diagonal");
        check(Boxes.rayHit(new Vec3(2, 0, 0), d, new Vec3(-1, -1, 5), new Vec3(1, 1, 7)) < 0, "ray parallel to an axis, outside the slab");

        FakeHost host = new FakeHost("1.16.5");
        host.floor = 0;
        PlayerView me = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        EntityView near = foe(1, EntityKind.PLAYER, 0, 64, 3.5, 0);
        EntityView far = foe(2, EntityKind.MONSTER, 0, 64, 5.0, 0);
        List<EntityView> both = list(far, near);
        check(Targets.onRay(host, me, both, 4.0) == near, "the nearest target under the gaze");
        check(Targets.onRay(host, me, both, 3.0) == null, "3.5 - 0.3 - 0.1 = 3.1: outside 3.0");
        check(Targets.onRay(host, me, list(foe(3, EntityKind.ANIMAL, 0, 64, 2, 0)), 4) == null, "an animal is not a target");
        check(Targets.onRay(host, me, list(new EntityView(4, EntityKind.PLAYER, new Vec3(0, 64, 2), Vec3.ZERO, 0.6, 1.8, 0, 0, false, false, false, "mort")), 4) == null, "neither is a dead one");
        check(Targets.onRay(host, me, list(foe(5, EntityKind.PLAYER, 2.0, 64, 3, 0)), 4) == null, "beside the gaze");
        host.blocks.put(new BlockPos(0, 65, 2), new BlockView("stone", 0));
        check(Targets.onRay(host, me, both, 4.0) == null, "a solid block between the eye and the target");
        host.blocks.put(new BlockPos(0, 65, 2), new BlockView("tallgrass", 0));
        check(Targets.onRay(host, me, both, 4.0) == near, "a block without collision does not obstruct");
        check(Targets.onRay(new FakeHost("1.16.5"), me, both, 4.0) == null, "unknown block: when in doubt, no target");
        EntityView side = foe(6, EntityKind.PLAYER, 3, 64, 0.5, 0);
        check(Targets.inCone(me, list(side, near), 6, 60) == near, "inside the cone");
        check(Targets.inCone(me, list(side), 6, 60) == null && Targets.inCone(me, list(side), 6, 180) == side, "outside the 60 cone, inside the 180 one");
        check(Targets.inCone(me, list(near), 3, 60) == null, "out of the cone's range");
        check(Targets.anyWithin(me, list(near), 4) && !Targets.anyWithin(me, list(near), 3) && !Targets.anyWithin(me, list(foe(7, EntityKind.ANIMAL, 0, 64, 1, 0)), 4), "anyWithin");
    }

    // --- Reach

    private static void reach() {
        FakeHost host = new FakeHost("1.16.5");
        host.floor = 0;
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        host.down.put(Key.ATTACK, true);
        ModuleManager m = with(host, new Reach());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 4.0, 0));
        ticks(m, 3);
        check(host.count("attack") == 0, "button already down at activation: no attack");
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.did("attack 7") && host.count("attack") == 1, "one press, one hit");
        ticks(m, 5);
        check(host.count("attack") == 1, "button held: no repeat");
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 6.0, 0));
        m.tick();
        check(host.count("attack") == 1, "target at 5.6 blocks: outside reach.distance 4");
        host.down.put(Key.ATTACK, false);
        m.tick();
        set(m, "reach.distance", "6");
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.count("attack") == 2, "reach.distance 6: hit at 5.6 blocks");
        set(m, "reach.distance", "10");
        check(m.config().find("reach.distance").serialize().equals("6.0"), "range capped at 6 blocks");
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        host.crosshairEntity = host.entities.get(0);
        m.tick();
        check(host.count("attack") == 2, "the crosshair already has the target: the game hits, the module does not");
        host.crosshairEntity = null;
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.blocks.put(new BlockPos(0, 65, 3), new BlockView("stone", 0));
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.count("attack") == 2, "wall between the player and the target");
        host.blocks.clear();
        host.entities = list(foe(8, EntityKind.ANIMAL, 0, 64, 4.0, 0));
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.count("attack") == 2, "an animal is not hit");
        FakeHost blind = new FakeHost("1.16.5");
        blind.capabilities = EnumSet.complementOf(EnumSet.of(Capability.BLOCKS));
        ModuleManager mb = ModuleCheck.manager(blind);
        mb.register(new Reach());
        check("missing capability: [BLOCKS]".equals(mb.enable("Reach")), "Reach requires BLOCKS for line of sight");
    }

    // --- Velocity

    private static void velocity() {
        FakeHost host = new FakeHost("1.8.9");
        ModuleManager m = with(host, new Velocity());
        VelocityPacket v = new VelocityPacket(1, 0.5, -1);
        check(m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v)).isCancelled() && !v.changed(), "0 and 0: the packet is ignored");
        set(m, "velocity.horizontal", "50");
        v = new VelocityPacket(1, 0.5, -1);
        PacketEvent e = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v));
        check(!e.isCancelled() && v.changed(), "horizontal 50, vertical 0: modified");
        near(0.5, v.x(), "x");
        near(0, v.y(), "y");
        near(-0.5, v.z(), "z");
        set(m, "velocity.vertical", "100");
        v = new VelocityPacket(1, 0.5, -1);
        m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v));
        near(0.5, v.y(), "vertical 100: y kept");
        v = new VelocityPacket(1, 0.5, -1);
        m.bus().post(new PacketEvent(PacketEvent.Direction.OUTBOUND, v));
        check(!v.changed(), "an outbound packet is not touched");
        check(!m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("x"))).isCancelled(), "nor is another packet");
        set(m, "velocity.horizontal", "0");
        set(m, "velocity.vertical", "100");
        v = new VelocityPacket(1, 0.5, -1);
        check(!m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v)).isCancelled() && v.x() == 0 && v.y() == 0.5, "horizontal 0, vertical 100: only the vertical remains");
    }

    // --- AutoClicker

    private static void autoClicker() {
        FakeHost host = new FakeHost("1.8.9");
        host.crosshairEntity = foe(9, EntityKind.PLAYER, 0, 64, 2, 0);
        ModuleManager m = with(host, new AutoClicker());
        set(m, "autoclicker.jitter", "0");
        set(m, "autoclicker.cps", "10");
        ticks(m, 20);
        check(host.count("click") == 0, "button released: no click");
        host.down.put(Key.ATTACK, true);
        ticks(m, 20);
        check(host.count("click ATTACK") == 10, "10 clicks per second: " + host.count("click ATTACK"));
        set(m, "autoclicker.cps", "20");
        int before = host.count("click");
        ticks(m, 20);
        check(host.count("click") - before == 20, "20 clicks per second: one per tick");
        set(m, "autoclicker.cps", "3");
        host.down.put(Key.ATTACK, false);
        ticks(m, 5);
        host.down.put(Key.ATTACK, true);
        before = host.count("click");
        ticks(m, 20);
        check(host.count("click") - before == 3, "3 clicks per second: " + (host.count("click") - before));
        ticks(m, 180);
        check(host.count("click") - before >= 29 && host.count("click") - before <= 31, "3 per second over 200 ticks (10 s): the fractional phase is kept: " + (host.count("click") - before));
        set(m, "autoclicker.cps", "10");
        set(m, "autoclicker.jitter", "50");
        host.down.put(Key.ATTACK, false);
        ticks(m, 5);
        host.down.put(Key.ATTACK, true);
        before = host.count("click");
        ticks(m, 400);
        int n = host.count("click") - before;
        check(n >= 180 && n <= 220, "50% jitter: average rate preserved: " + n);
        host.crosshairEntity = null;
        before = host.count("click");
        ticks(m, 40);
        check(host.count("click") == before, "crosshair without entity: no click");
        set(m, "autoclicker.onlyentity", "false");
        ticks(m, 40);
        check(host.count("click") > before, "autoclicker.onlyentity false: clicks everywhere");
    }

    // --- CritAura

    private static void critAura() {
        EntityView target = foe(7, EntityKind.PLAYER, 0, 65.5, 1.5, 0);
        for (String v : new String[] {"1.8.9", "1.20.4"}) {
            FakeHost host = new FakeHost(v);
            host.crosshairEntity = target;
            host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, true, FakeHost.hotbar());
            ModuleManager m = with(host, new CritAura());
            m.tick();
            boolean sprintAllowed = v.equals("1.8.9");
            check(host.count("attack") == (sprintAllowed ? 1 : 0), v + ": falling and sprinting (critical before 1.9 only)");
            host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, false, FakeHost.hotbar());
            m.tick();
            check(host.count("attack") == 1, v + ": falling, not sprinting");
        }
        FakeHost host = new FakeHost("1.20.4");
        host.crosshairEntity = target;
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, false, FakeHost.hotbar());
        ModuleManager m = with(host, new CritAura());
        m.tick();
        ticks(m, 11);
        check(host.count("attack") == 1, "critaura.delay 12: no second hit before 12 ticks");
        m.tick();
        check(host.count("attack") == 2, "the twelfth tick: hit");
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, 0.3, 0), false, false, false, FakeHost.hotbar());
        ticks(m, 20);
        check(host.count("attack") == 2, "rising: no hit");
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, true, false, FakeHost.hotbar());
        ticks(m, 20);
        check(host.count("attack") == 2, "in water: no hit");
        host.crosshairEntity = foe(8, EntityKind.ANIMAL, 0, 65.5, 1.5, 0);
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, false, FakeHost.hotbar());
        ticks(m, 20);
        check(host.count("attack") == 2, "an animal is not a target");
        host.crosshairEntity = foe(9, EntityKind.PLAYER, 0, 65.5, 5, 0);
        ticks(m, 20);
        check(host.count("attack") == 2, "target beyond critaura.range");
        // on the ground: the module jumps by itself; the pulse lasts one tick (the scheduler releases it before the modules' next tick)
        host.crosshairEntity = target;
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        m.tick();
        check(host.did("hold JUMP true") && !host.did("hold JUMP false"), "on the ground: jump");
        m.tick();
        check(host.did("hold JUMP false") && host.count("attack") == 2, "the pulse lasts one tick, no hit on the ground");
        set(m, "critaura.jump", "false");
        m.tick();   // releases the pulse in progress
        check(!host.isDown(Key.JUMP), "critaura.jump false: the key is released");
        int holds = host.count("hold JUMP");
        ticks(m, 5);
        check(host.count("hold JUMP") == holds, "critaura.jump false: no jump");
        host.down.put(Key.JUMP, true);
        set(m, "critaura.jump", "true");
        ticks(m, 5);
        check(host.count("hold JUMP") == holds, "the player is already jumping: nothing to force");
    }

    // --- HitSelect

    private static void hitSelect() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = with(host, new HitSelect());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 5));
        check(m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 5 > 0: cancelled");
        check(!m.bus().post(new AttackEvent(99)).isCancelled(), "unknown target: passes");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 0));
        check(!m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 0: passes");
        set(m, "hitselect.maxhurt", "5");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 5));
        check(!m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 5, maxhurt 5: passes");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 6));
        check(m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 6, maxhurt 5: cancelled");
        m.disable("HitSelect");
        check(!m.bus().post(new AttackEvent(7)).isCancelled(), "module off: passes");
    }

    // --- WTap, STap

    private static void taps() {
        FakeHost host = new FakeHost("1.20.4");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, true, FakeHost.hotbar());
        ModuleManager m = with(host, new WTap());
        m.bus().post(new AttackEvent(7));
        check(host.did("hold SPRINT true") && !host.did("hold SPRINT false"), "WTap: sprint forced after the hit");
        m.tick();
        check(!host.did("hold SPRINT false"), "not yet");
        m.tick();
        check(host.did("hold SPRINT false"), "released on the second tick (wtap.ticks 2)");
        host.down.put(Key.SPRINT, true);
        int holds = host.count("hold SPRINT");
        m.bus().post(new AttackEvent(7));
        ticks(m, 3);
        check(host.count("hold SPRINT") == holds, "sprint already down: nothing to do");
        host.down.put(Key.SPRINT, false);
        // an attack cancelled by HitSelect (which listens first) triggers nothing
        m.register(new HitSelect());
        m.enable("HitSelect");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 5));
        holds = host.count("hold SPRINT");
        check(m.bus().post(new AttackEvent(7)).isCancelled() && host.count("hold SPRINT") == holds, "attack cancelled: WTap does not react");
        m.disable("WTap");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 0));
        m.bus().post(new AttackEvent(7));
        check(host.count("hold SPRINT") == holds, "WTap off: nothing");

        FakeHost h2 = new FakeHost("1.8.9");
        h2.down.put(Key.FORWARD, true);
        ModuleManager s = with(h2, new STap());
        s.bus().post(new AttackEvent(7));
        check(h2.did("hold FORWARD false") && h2.did("hold BACK true"), "STap: backward pressed, forward released");
        ticks(s, 2);
        check(h2.did("hold FORWARD true") && h2.did("hold BACK false") && h2.isDown(Key.FORWARD) && !h2.isDown(Key.BACK), "STap: keys restored as they were");
        set(s, "stap.ticks", "4");
        s.bus().post(new AttackEvent(7));
        ticks(s, 3);
        check(!h2.isDown(Key.FORWARD) && h2.isDown(Key.BACK), "stap.ticks 4: still running on the third tick");
        ticks(s, 1);
        check(h2.isDown(Key.FORWARD) && !h2.isDown(Key.BACK), "stap.ticks 4: done on the fourth");
    }

    // --- BlockHit, SwordBlock: 1.8.9 only

    private static void swords() {
        FakeHost host = new FakeHost("1.8.9");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar("iron_sword"));
        ModuleManager m = with(host, new BlockHit());
        m.bus().post(new AttackEvent(7));
        check(host.did("hold USE true") && !host.did("hold USE false"), "BlockHit: guard raised after the hit");
        ticks(m, 2);
        check(!host.did("hold USE false"), "blockhit.ticks 3: not before the third tick");
        ticks(m, 1);
        check(host.did("hold USE false"), "guard lowered");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar("stick"));
        int holds = host.count("hold USE");
        m.bus().post(new AttackEvent(7));
        ticks(m, 5);
        check(host.count("hold USE") == holds, "no sword: nothing");

        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar("diamond_sword"));
        ModuleManager b = with(host, new SwordBlock());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 3, 0));
        holds = host.count("hold USE");
        b.tick();
        check(host.count("hold USE") == holds + 1 && host.isDown(Key.USE), "SwordBlock: guard raised, opponent at 3 blocks");
        ticks(b, 5);
        check(host.count("hold USE") == holds + 1, "only once while the opponent is there");
        host.entities = list();
        b.tick();
        check(!host.isDown(Key.USE), "nobody left: guard lowered");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 3, 0));
        b.tick();
        check(host.isDown(Key.USE), "the opponent returns: guard raised again");
        b.disable("SwordBlock");
        check(!host.isDown(Key.USE), "module off: guard lowered");
        host.down.put(Key.USE, true);
        holds = host.count("hold USE");
        b.enable("SwordBlock");
        ticks(b, 3);
        check(host.count("hold USE") == holds, "the player already holds right click: the module leaves it alone");
        for (String v : new String[] {"1.16.1", "1.16.5", "1.20.4", "1.21.11"}) {
            ModuleManager o = ModuleCheck.manager(new FakeHost(v));
            o.register(new BlockHit());
            o.register(new SwordBlock());
            check(o.enable("BlockHit").startsWith("out of range (1.8.9..1.8.9, version " + v + ")") && o.enable("SwordBlock").startsWith("out of range (1.8.9..1.8.9"), v + ": refused outside 1.8.9");
        }
    }

    // --- AimAssist

    private static void aimAssist() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        host.entities = list(foe(7, EntityKind.PLAYER, 1, 64, 4, 0));
        ModuleManager m = with(host, new AimAssist());
        ticks(m, 5);
        check(host.count("rotation") == 0, "attack not held: the gaze does not move");
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.actions.get(host.actions.size() - 1).startsWith("rotation -3.0 "), "first step capped at aimassist.maxstep 3: " + host.actions);
        ticks(m, 60);
        double want = Math.toDegrees(Math.atan2(-1, 4));
        double wantPitch = Math.toDegrees(-Math.atan2(-0.72, Math.sqrt(17)));
        check(Math.abs(host.player.rotation.yaw - want) < 0.5 && Math.abs(host.player.rotation.pitch - wantPitch) < 0.5,
                "the gaze converges on the target: " + host.player.rotation.yaw + " " + host.player.rotation.pitch + " for " + want + " " + wantPitch);
        int turns = host.count("rotation");
        ticks(m, 10);
        check(host.count("rotation") == turns, "arrived: the dead zone stops micro-steps");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, -4, 0));
        turns = host.count("rotation");
        ticks(m, 5);
        check(host.count("rotation") == turns, "target behind: outside the cone");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 10, 0));
        ticks(m, 5);
        check(host.count("rotation") == turns, "target at 10 blocks: outside aimassist.range");
        host.entities = list(foe(7, EntityKind.ANIMAL, 1, 64, 4, 0));
        ticks(m, 5);
        check(host.count("rotation") == turns, "an animal is not a target");
        host.entities = list(foe(7, EntityKind.PLAYER, 1, 64, 4, 0));
        host.down.put(Key.ATTACK, false);
        ticks(m, 3);
        check(host.count("rotation") == turns, "button released");
        set(m, "aimassist.onlyattacking", "false");
        m.tick();
        check(host.count("rotation") == turns + 1, "aimassist.onlyattacking false: acts without a click");
    }

    // --- LagCompensation

    private static void lagCompensation() {
        FakeHost host = new FakeHost("1.16.5");
        host.latency = 100;
        ModuleManager m = with(host, new LagCompensation());
        LagCompensation lag = (LagCompensation) m.find("LagCompensation");
        EntityView first = foe(7, EntityKind.PLAYER, 0, 64, 10, 0);
        EntityView second = foe(7, EntityKind.PLAYER, 0, 64, 11, 0);
        host.entities = list(first);
        m.tick();
        near(100, lag.ping(), "first latency");
        check(lag.predicted(first).equals(first.pos), "speed unknown: seen position");
        host.entities = list(second);
        m.tick();
        near(12, lag.predicted(second).z, "11 + speed 1 x (100 / 50) x factor 0.5");
        host.latency = 200;
        m.tick();
        near(110, lag.ping(), "smoothed latency: 0.9 x 100 + 0.1 x 200");
        set(m, "lagcompensation.factor", "2");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 12, 0));
        m.tick();
        near(15, lag.predicted(foe(7, EntityKind.PLAYER, 0, 64, 12, 0)).z, "offset capped at lagcompensation.max 3: 12 + 3");
        host.latency = -1;
        m.disable("LagCompensation");
        m.enable("LagCompensation");
        host.entities = list(first);
        m.tick();
        host.entities = list(second);
        m.tick();
        check(lag.ping() < 0 && lag.predicted(second).equals(second.pos), "latency unknown: seen position");
        // view: the list itself when the module is off, a corrected copy when it is active
        host.latency = 100;
        List<EntityView> original = list(second);
        m.disable("LagCompensation");
        check(LagCompensation.view(m, original) == original, "module off: same list");
        m.enable("LagCompensation");
        host.entities = list(first);
        m.tick();
        host.entities = list(second);
        m.tick();
        List<EntityView> shifted = LagCompensation.view(m, original);
        check(shifted != original && shifted.get(0).id == 7 && shifted.get(0).pos.z > 11.9, "module active: copy at the predicted position: " + shifted.get(0).pos);
        // an entity that disappears leaves no speed behind: if it returns, it is not guessed
        host.entities = list();
        m.tick();
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 40, 0));
        m.tick();
        check(lag.predicted(foe(7, EntityKind.PLAYER, 0, 64, 40, 0)).z == 40, "entity returned: no inherited speed");

        // AimAssist aims at the predicted position when LagCompensation is active: the target advances 0.25 block per tick in x
        double yawWith = 0;
        double yawWithout = 0;
        for (boolean withLag : new boolean[] {false, true}) {
            FakeHost h = new FakeHost("1.16.5");
            h.latency = 100;
            h.down.put(Key.ATTACK, true);
            ModuleManager mm = ModuleCheck.manager(h);
            mm.register(new LagCompensation());
            mm.register(new AimAssist());
            if (withLag) mm.enable("LagCompensation");
            mm.enable("AimAssist");
            set(mm, "aimassist.maxstep", "20");
            set(mm, "aimassist.speed", "1");
            set(mm, "aimassist.fov", "120");
            for (int step = 1; step <= 3; step++) {
                h.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());   // the gaze restarts from zero each tick
                h.entities = list(foe(7, EntityKind.PLAYER, 0.25 * step, 64, 4, 0));
                mm.tick();
            }
            if (withLag) yawWith = h.player.rotation.yaw;
            else yawWithout = h.player.rotation.yaw;
        }
        near(Math.toDegrees(Math.atan2(-0.75, 4)), yawWithout, "without compensation: aims at the seen position (x = 0.75)");
        near(Math.toDegrees(Math.atan2(-1.0, 4)), yawWith, "with compensation: aims 0.25 block further (speed 0.25 x (100 / 50) x 0.5)");
    }

    // --- ranges

    private static void registry() {
        String[] everywhere = {"LagCompensation", "Reach", "Velocity", "AutoClicker", "CritAura", "HitSelect", "WTap", "STap", "AimAssist"};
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
                String where = v + (inWorld ? " in game" : " out of game") + ": ";
                int from = line.indexOf("enabled=[") + "enabled=[".length();
                List<String> enabled = Arrays.asList(line.substring(from, line.indexOf(']', from)).split(", "));
                boolean legacy = v.equals("1.8.9");
                check(line.contains("BlockHit:range") == !legacy && line.contains("SwordBlock:range") == !legacy, where + "BlockHit and SwordBlock refused outside 1.8.9: " + line);
                check(enabled.contains("BlockHit") == legacy && enabled.contains("SwordBlock") == legacy, where + "BlockHit and SwordBlock enabled in 1.8.9 only: " + line);
                for (String name : everywhere) check(enabled.contains(name), where + name + " enabled: " + line);
                check(line.contains("errors=0 ticked=yes ok"), where + line);
            }
        }
    }
}
