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

/** Contrôles des modules PvP : géométrie du visé, puis chaque module contre un monde de test, puis leurs plages. */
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

    // --- aides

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
        check(m.config().find(key).deserialize(value), "reglage " + key + " = " + value);
    }

    // --- Boxes et Targets

    private static void geometry() {
        Vec3 o = Vec3.ZERO;
        Vec3 d = new Vec3(0, 0, 1);
        near(5, Boxes.rayHit(o, d, new Vec3(-1, -1, 5), new Vec3(1, 1, 7)), "boite devant");
        check(Boxes.rayHit(o, d, new Vec3(3, -1, 5), new Vec3(5, 1, 7)) < 0, "boite a cote");
        near(0, Boxes.rayHit(o, d, new Vec3(-1, -1, -1), new Vec3(1, 1, 1)), "origine dans la boite");
        check(Boxes.rayHit(o, d, new Vec3(-1, -1, -7), new Vec3(1, 1, -5)) < 0, "boite derriere");
        near(4 * Math.sqrt(2), Boxes.rayHit(o, new Vec3(1, 0, 1).normalize(), new Vec3(4, -1, 4), new Vec3(6, 1, 6)), "diagonale");
        check(Boxes.rayHit(new Vec3(2, 0, 0), d, new Vec3(-1, -1, 5), new Vec3(1, 1, 7)) < 0, "rayon parallele a un axe, hors de la tranche");

        FakeHost host = new FakeHost("1.16.5");
        host.floor = 0;
        PlayerView me = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        EntityView near = foe(1, EntityKind.PLAYER, 0, 64, 3.5, 0);
        EntityView far = foe(2, EntityKind.MONSTER, 0, 64, 5.0, 0);
        List<EntityView> both = list(far, near);
        check(Targets.onRay(host, me, both, 4.0) == near, "la cible la plus proche sous le regard");
        check(Targets.onRay(host, me, both, 3.0) == null, "3,5 - 0,3 - 0,1 = 3,1 : hors de 3,0");
        check(Targets.onRay(host, me, list(foe(3, EntityKind.ANIMAL, 0, 64, 2, 0)), 4) == null, "un animal n'est pas une cible");
        check(Targets.onRay(host, me, list(new EntityView(4, EntityKind.PLAYER, new Vec3(0, 64, 2), Vec3.ZERO, 0.6, 1.8, 0, 0, false, false, false, "mort")), 4) == null, "un mort non plus");
        check(Targets.onRay(host, me, list(foe(5, EntityKind.PLAYER, 2.0, 64, 3, 0)), 4) == null, "a cote du regard");
        host.blocks.put(new BlockPos(0, 65, 2), new BlockView("stone", 0));
        check(Targets.onRay(host, me, both, 4.0) == null, "un bloc plein entre l'oeil et la cible");
        host.blocks.put(new BlockPos(0, 65, 2), new BlockView("tallgrass", 0));
        check(Targets.onRay(host, me, both, 4.0) == near, "un bloc sans collision ne gene pas");
        check(Targets.onRay(new FakeHost("1.16.5"), me, both, 4.0) == null, "bloc inconnu : dans le doute, pas de cible");
        EntityView side = foe(6, EntityKind.PLAYER, 3, 64, 0.5, 0);
        check(Targets.inCone(me, list(side, near), 6, 60) == near, "dans le cone");
        check(Targets.inCone(me, list(side), 6, 60) == null && Targets.inCone(me, list(side), 6, 180) == side, "hors du cone de 60, dans celui de 180");
        check(Targets.inCone(me, list(near), 3, 60) == null, "hors de portee du cone");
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
        check(host.count("attack") == 0, "bouton deja enfonce a l'activation : pas d'attaque");
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.did("attack 7") && host.count("attack") == 1, "un appui, un coup");
        ticks(m, 5);
        check(host.count("attack") == 1, "bouton maintenu : pas de repetition");
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 6.0, 0));
        m.tick();
        check(host.count("attack") == 1, "cible a 5,6 blocs : hors de reach.distance 4");
        host.down.put(Key.ATTACK, false);
        m.tick();
        set(m, "reach.distance", "6");
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.count("attack") == 2, "reach.distance 6 : coup a 5,6 blocs");
        set(m, "reach.distance", "10");
        check(m.config().find("reach.distance").serialize().equals("6.0"), "portee bornee a 6 blocs");
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        host.crosshairEntity = host.entities.get(0);
        m.tick();
        check(host.count("attack") == 2, "le reticule a deja la cible : le jeu frappe, le module non");
        host.crosshairEntity = null;
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.blocks.put(new BlockPos(0, 65, 3), new BlockView("stone", 0));
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.count("attack") == 2, "mur entre le joueur et la cible");
        host.blocks.clear();
        host.entities = list(foe(8, EntityKind.ANIMAL, 0, 64, 4.0, 0));
        host.down.put(Key.ATTACK, false);
        m.tick();
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.count("attack") == 2, "un animal n'est pas frappe");
        FakeHost blind = new FakeHost("1.16.5");
        blind.capabilities = EnumSet.complementOf(EnumSet.of(Capability.BLOCKS));
        ModuleManager mb = ModuleCheck.manager(blind);
        mb.register(new Reach());
        check("capacite manquante : [BLOCKS]".equals(mb.enable("Reach")), "Reach exige BLOCKS pour la ligne de vue");
    }

    // --- Velocity

    private static void velocity() {
        FakeHost host = new FakeHost("1.8.9");
        ModuleManager m = with(host, new Velocity());
        VelocityPacket v = new VelocityPacket(1, 0.5, -1);
        check(m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v)).isCancelled() && !v.changed(), "0 et 0 : le paquet est ignore");
        set(m, "velocity.horizontal", "50");
        v = new VelocityPacket(1, 0.5, -1);
        PacketEvent e = m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v));
        check(!e.isCancelled() && v.changed(), "horizontal 50, vertical 0 : modifie");
        near(0.5, v.x(), "x");
        near(0, v.y(), "y");
        near(-0.5, v.z(), "z");
        set(m, "velocity.vertical", "100");
        v = new VelocityPacket(1, 0.5, -1);
        m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v));
        near(0.5, v.y(), "vertical 100 : y garde");
        v = new VelocityPacket(1, 0.5, -1);
        m.bus().post(new PacketEvent(PacketEvent.Direction.OUTBOUND, v));
        check(!v.changed(), "un paquet sortant n'est pas touche");
        check(!m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket("x"))).isCancelled(), "un autre paquet non plus");
        set(m, "velocity.horizontal", "0");
        set(m, "velocity.vertical", "100");
        v = new VelocityPacket(1, 0.5, -1);
        check(!m.bus().post(new PacketEvent(PacketEvent.Direction.INBOUND, v)).isCancelled() && v.x() == 0 && v.y() == 0.5, "horizontal 0, vertical 100 : seul le vertical reste");
    }

    // --- AutoClicker

    private static void autoClicker() {
        FakeHost host = new FakeHost("1.8.9");
        host.crosshairEntity = foe(9, EntityKind.PLAYER, 0, 64, 2, 0);
        ModuleManager m = with(host, new AutoClicker());
        set(m, "autoclicker.jitter", "0");
        set(m, "autoclicker.cps", "10");
        ticks(m, 20);
        check(host.count("click") == 0, "bouton relache : aucun clic");
        host.down.put(Key.ATTACK, true);
        ticks(m, 20);
        check(host.count("click ATTACK") == 10, "10 clics par seconde : " + host.count("click ATTACK"));
        set(m, "autoclicker.cps", "20");
        int before = host.count("click");
        ticks(m, 20);
        check(host.count("click") - before == 20, "20 clics par seconde : un par tick");
        set(m, "autoclicker.cps", "3");
        host.down.put(Key.ATTACK, false);
        ticks(m, 5);
        host.down.put(Key.ATTACK, true);
        before = host.count("click");
        ticks(m, 20);
        check(host.count("click") - before == 3, "3 clics par seconde : " + (host.count("click") - before));
        ticks(m, 180);
        check(host.count("click") - before >= 29 && host.count("click") - before <= 31, "3 par seconde sur 200 ticks (10 s) : la phase fractionnaire se garde : " + (host.count("click") - before));
        set(m, "autoclicker.cps", "10");
        set(m, "autoclicker.jitter", "50");
        host.down.put(Key.ATTACK, false);
        ticks(m, 5);
        host.down.put(Key.ATTACK, true);
        before = host.count("click");
        ticks(m, 400);
        int n = host.count("click") - before;
        check(n >= 180 && n <= 220, "gigue de 50 % : debit moyen conserve : " + n);
        host.crosshairEntity = null;
        before = host.count("click");
        ticks(m, 40);
        check(host.count("click") == before, "reticule sans entite : aucun clic");
        set(m, "autoclicker.onlyentity", "false");
        ticks(m, 40);
        check(host.count("click") > before, "autoclicker.onlyentity faux : clique partout");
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
            check(host.count("attack") == (sprintAllowed ? 1 : 0), v + " : en chute et en sprint (critique avant 1.9 seulement)");
            host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, false, FakeHost.hotbar());
            m.tick();
            check(host.count("attack") == 1, v + " : en chute, sans sprint");
        }
        FakeHost host = new FakeHost("1.20.4");
        host.crosshairEntity = target;
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, false, FakeHost.hotbar());
        ModuleManager m = with(host, new CritAura());
        m.tick();
        ticks(m, 11);
        check(host.count("attack") == 1, "critaura.delay 12 : pas de second coup avant 12 ticks");
        m.tick();
        check(host.count("attack") == 2, "le douzieme tick : coup");
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, 0.3, 0), false, false, false, FakeHost.hotbar());
        ticks(m, 20);
        check(host.count("attack") == 2, "en montee : pas de coup");
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, true, false, FakeHost.hotbar());
        ticks(m, 20);
        check(host.count("attack") == 2, "dans l'eau : pas de coup");
        host.crosshairEntity = foe(8, EntityKind.ANIMAL, 0, 65.5, 1.5, 0);
        host.player = body(0, 66, 0, 0, 0, new Vec3(0, -0.3, 0), false, false, false, FakeHost.hotbar());
        ticks(m, 20);
        check(host.count("attack") == 2, "un animal n'est pas une cible");
        host.crosshairEntity = foe(9, EntityKind.PLAYER, 0, 65.5, 5, 0);
        ticks(m, 20);
        check(host.count("attack") == 2, "cible a plus de critaura.range");
        // au sol : le module saute seul ; l'impulsion dure un tick (le planificateur la relache avant le tick suivant des modules)
        host.crosshairEntity = target;
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        m.tick();
        check(host.did("hold JUMP true") && !host.did("hold JUMP false"), "au sol : saut");
        m.tick();
        check(host.did("hold JUMP false") && host.count("attack") == 2, "l'impulsion dure un tick, aucun coup au sol");
        set(m, "critaura.jump", "false");
        m.tick();   // relache l'impulsion en cours
        check(!host.isDown(Key.JUMP), "critaura.jump faux : la touche est relachee");
        int holds = host.count("hold JUMP");
        ticks(m, 5);
        check(host.count("hold JUMP") == holds, "critaura.jump faux : pas de saut");
        host.down.put(Key.JUMP, true);
        set(m, "critaura.jump", "true");
        ticks(m, 5);
        check(host.count("hold JUMP") == holds, "le joueur saute deja : rien a forcer");
    }

    // --- HitSelect

    private static void hitSelect() {
        FakeHost host = new FakeHost("1.16.5");
        ModuleManager m = with(host, new HitSelect());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 5));
        check(m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 5 > 0 : annulee");
        check(!m.bus().post(new AttackEvent(99)).isCancelled(), "cible inconnue : passe");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 0));
        check(!m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 0 : passe");
        set(m, "hitselect.maxhurt", "5");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 5));
        check(!m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 5, maxhurt 5 : passe");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 6));
        check(m.bus().post(new AttackEvent(7)).isCancelled(), "hurtTime 6, maxhurt 5 : annulee");
        m.disable("HitSelect");
        check(!m.bus().post(new AttackEvent(7)).isCancelled(), "module coupe : passe");
    }

    // --- WTap, STap

    private static void taps() {
        FakeHost host = new FakeHost("1.20.4");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, true, FakeHost.hotbar());
        ModuleManager m = with(host, new WTap());
        m.bus().post(new AttackEvent(7));
        check(host.did("hold SPRINT true") && !host.did("hold SPRINT false"), "WTap : sprint force apres le coup");
        m.tick();
        check(!host.did("hold SPRINT false"), "pas encore");
        m.tick();
        check(host.did("hold SPRINT false"), "relache au deuxieme tick (wtap.ticks 2)");
        host.down.put(Key.SPRINT, true);
        int holds = host.count("hold SPRINT");
        m.bus().post(new AttackEvent(7));
        ticks(m, 3);
        check(host.count("hold SPRINT") == holds, "sprint deja enfonce : rien a faire");
        host.down.put(Key.SPRINT, false);
        // une attaque annulee par HitSelect (qui ecoute avant) ne declenche rien
        m.register(new HitSelect());
        m.enable("HitSelect");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 5));
        holds = host.count("hold SPRINT");
        check(m.bus().post(new AttackEvent(7)).isCancelled() && host.count("hold SPRINT") == holds, "attaque annulee : WTap ne reagit pas");
        m.disable("WTap");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 2, 0));
        m.bus().post(new AttackEvent(7));
        check(host.count("hold SPRINT") == holds, "WTap coupe : rien");

        FakeHost h2 = new FakeHost("1.8.9");
        h2.down.put(Key.FORWARD, true);
        ModuleManager s = with(h2, new STap());
        s.bus().post(new AttackEvent(7));
        check(h2.did("hold FORWARD false") && h2.did("hold BACK true"), "STap : marche arriere, marche avant lachee");
        ticks(s, 2);
        check(h2.did("hold FORWARD true") && h2.did("hold BACK false") && h2.isDown(Key.FORWARD) && !h2.isDown(Key.BACK), "STap : touches remises comme elles etaient");
        set(s, "stap.ticks", "4");
        s.bus().post(new AttackEvent(7));
        ticks(s, 3);
        check(!h2.isDown(Key.FORWARD) && h2.isDown(Key.BACK), "stap.ticks 4 : toujours en cours au troisieme tick");
        ticks(s, 1);
        check(h2.isDown(Key.FORWARD) && !h2.isDown(Key.BACK), "stap.ticks 4 : fini au quatrieme");
    }

    // --- BlockHit, SwordBlock : 1.8.9 seulement

    private static void swords() {
        FakeHost host = new FakeHost("1.8.9");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar("iron_sword"));
        ModuleManager m = with(host, new BlockHit());
        m.bus().post(new AttackEvent(7));
        check(host.did("hold USE true") && !host.did("hold USE false"), "BlockHit : garde levee apres le coup");
        ticks(m, 2);
        check(!host.did("hold USE false"), "blockhit.ticks 3 : pas avant le troisieme tick");
        ticks(m, 1);
        check(host.did("hold USE false"), "garde baissee");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar("stick"));
        int holds = host.count("hold USE");
        m.bus().post(new AttackEvent(7));
        ticks(m, 5);
        check(host.count("hold USE") == holds, "pas d'epee : rien");

        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar("diamond_sword"));
        ModuleManager b = with(host, new SwordBlock());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 3, 0));
        holds = host.count("hold USE");
        b.tick();
        check(host.count("hold USE") == holds + 1 && host.isDown(Key.USE), "SwordBlock : garde levee, adversaire a 3 blocs");
        ticks(b, 5);
        check(host.count("hold USE") == holds + 1, "une seule fois tant que l'adversaire est la");
        host.entities = list();
        b.tick();
        check(!host.isDown(Key.USE), "plus personne : garde baissee");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 3, 0));
        b.tick();
        check(host.isDown(Key.USE), "il revient : garde relevee");
        b.disable("SwordBlock");
        check(!host.isDown(Key.USE), "module coupe : garde baissee");
        host.down.put(Key.USE, true);
        holds = host.count("hold USE");
        b.enable("SwordBlock");
        ticks(b, 3);
        check(host.count("hold USE") == holds, "le joueur tient deja le clic droit : le module n'y touche pas");
        for (String v : new String[] {"1.16.1", "1.16.5", "1.20.4", "1.21.11"}) {
            ModuleManager o = ModuleCheck.manager(new FakeHost(v));
            o.register(new BlockHit());
            o.register(new SwordBlock());
            check(o.enable("BlockHit").startsWith("hors plage (1.8.9..1.8.9, version " + v + ")") && o.enable("SwordBlock").startsWith("hors plage (1.8.9..1.8.9"), v + " : refus hors de 1.8.9");
        }
    }

    // --- AimAssist

    private static void aimAssist() {
        FakeHost host = new FakeHost("1.16.5");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        host.entities = list(foe(7, EntityKind.PLAYER, 1, 64, 4, 0));
        ModuleManager m = with(host, new AimAssist());
        ticks(m, 5);
        check(host.count("rotation") == 0, "attaque non maintenue : le regard ne bouge pas");
        host.down.put(Key.ATTACK, true);
        m.tick();
        check(host.actions.get(host.actions.size() - 1).startsWith("rotation -3.0 "), "premier pas borne a aimassist.maxstep 3 : " + host.actions);
        ticks(m, 60);
        double want = Math.toDegrees(Math.atan2(-1, 4));
        double wantPitch = Math.toDegrees(-Math.atan2(-0.72, Math.sqrt(17)));
        check(Math.abs(host.player.rotation.yaw - want) < 0.5 && Math.abs(host.player.rotation.pitch - wantPitch) < 0.5,
                "le regard converge vers la cible : " + host.player.rotation.yaw + " " + host.player.rotation.pitch + " pour " + want + " " + wantPitch);
        int turns = host.count("rotation");
        ticks(m, 10);
        check(host.count("rotation") == turns, "arrive : la zone morte arrete les micro-pas");
        host.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, -4, 0));
        turns = host.count("rotation");
        ticks(m, 5);
        check(host.count("rotation") == turns, "cible derriere : hors du cone");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 10, 0));
        ticks(m, 5);
        check(host.count("rotation") == turns, "cible a 10 blocs : hors de aimassist.range");
        host.entities = list(foe(7, EntityKind.ANIMAL, 1, 64, 4, 0));
        ticks(m, 5);
        check(host.count("rotation") == turns, "un animal n'est pas une cible");
        host.entities = list(foe(7, EntityKind.PLAYER, 1, 64, 4, 0));
        host.down.put(Key.ATTACK, false);
        ticks(m, 3);
        check(host.count("rotation") == turns, "bouton relache");
        set(m, "aimassist.onlyattacking", "false");
        m.tick();
        check(host.count("rotation") == turns + 1, "aimassist.onlyattacking faux : agit sans clic");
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
        near(100, lag.ping(), "premiere latence");
        check(lag.predicted(first).equals(first.pos), "vitesse inconnue : position vue");
        host.entities = list(second);
        m.tick();
        near(12, lag.predicted(second).z, "11 + vitesse 1 x (100 / 50) x facteur 0,5");
        host.latency = 200;
        m.tick();
        near(110, lag.ping(), "latence lissee : 0,9 x 100 + 0,1 x 200");
        set(m, "lagcompensation.factor", "2");
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 12, 0));
        m.tick();
        near(15, lag.predicted(foe(7, EntityKind.PLAYER, 0, 64, 12, 0)).z, "decalage borne a lagcompensation.max 3 : 12 + 3");
        host.latency = -1;
        m.disable("LagCompensation");
        m.enable("LagCompensation");
        host.entities = list(first);
        m.tick();
        host.entities = list(second);
        m.tick();
        check(lag.ping() < 0 && lag.predicted(second).equals(second.pos), "latence inconnue : position vue");
        // view : la liste elle-meme quand le module est coupe, une copie corrigee quand il est actif
        host.latency = 100;
        List<EntityView> original = list(second);
        m.disable("LagCompensation");
        check(LagCompensation.view(m, original) == original, "module coupe : meme liste");
        m.enable("LagCompensation");
        host.entities = list(first);
        m.tick();
        host.entities = list(second);
        m.tick();
        List<EntityView> shifted = LagCompensation.view(m, original);
        check(shifted != original && shifted.get(0).id == 7 && shifted.get(0).pos.z > 11.9, "module actif : copie a la position predite : " + shifted.get(0).pos);
        // une entite qui disparait ne laisse pas de vitesse : si elle revient, on ne la devine pas
        host.entities = list();
        m.tick();
        host.entities = list(foe(7, EntityKind.PLAYER, 0, 64, 40, 0));
        m.tick();
        check(lag.predicted(foe(7, EntityKind.PLAYER, 0, 64, 40, 0)).z == 40, "entite revenue : pas de vitesse heritee");

        // AimAssist vise la position predite quand LagCompensation est actif : la cible avance de 0,25 bloc par tick en x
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
                h.player = body(0, 64, 0, 0, 0, Vec3.ZERO, true, false, false, FakeHost.hotbar());   // le regard repart de zero a chaque tick
                h.entities = list(foe(7, EntityKind.PLAYER, 0.25 * step, 64, 4, 0));
                mm.tick();
            }
            if (withLag) yawWith = h.player.rotation.yaw;
            else yawWithout = h.player.rotation.yaw;
        }
        near(Math.toDegrees(Math.atan2(-0.75, 4)), yawWithout, "sans compensation : vise la position vue (x = 0,75)");
        near(Math.toDegrees(Math.atan2(-1.0, 4)), yawWith, "avec compensation : vise 0,25 bloc plus loin (vitesse 0,25 x (100 / 50) x 0,5)");
    }

    // --- plages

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
                String where = v + (inWorld ? " en partie" : " hors partie") + " : ";
                int from = line.indexOf("enabled=[") + "enabled=[".length();
                List<String> enabled = Arrays.asList(line.substring(from, line.indexOf(']', from)).split(", "));
                boolean legacy = v.equals("1.8.9");
                check(line.contains("BlockHit:range") == !legacy && line.contains("SwordBlock:range") == !legacy, where + "BlockHit et SwordBlock refuses hors 1.8.9 : " + line);
                check(enabled.contains("BlockHit") == legacy && enabled.contains("SwordBlock") == legacy, where + "BlockHit et SwordBlock actifs en 1.8.9 seulement : " + line);
                for (String name : everywhere) check(enabled.contains(name), where + name + " actif : " + line);
                check(line.contains("errors=0 ticked=yes ok"), where + line);
            }
        }
    }
}
