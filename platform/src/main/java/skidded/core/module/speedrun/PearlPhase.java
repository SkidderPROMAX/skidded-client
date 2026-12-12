package skidded.core.module.speedrun;

import skidded.core.math.BlockPos;
import skidded.core.math.Vec3;
import skidded.core.module.BlockView;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.EntityKind;
import skidded.core.module.EntityView;
import skidded.core.module.Host;
import skidded.core.module.McVersion;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.render.Renderer2D;

/**
 * Simule le vol d'une perle d'ender et annonce où elle atterrit. Physique du jeu, identique de 1.8.9 à 1.21 : à chaque tick la
 * perle avance de sa vitesse, puis la vitesse est multipliée par 0,99 (0,8 dans l'eau) et perd 0,03 en y. Lancée, elle part du
 * regard à la vitesse 1,5 ; depuis 1.9 elle garde en plus l'élan du joueur (en y seulement s'il n'est pas au sol).
 *
 * <p>Deux usages : « .pearl » donne l'atterrissage d'un lancer fait maintenant dans la direction du regard ; en vol, la perle du
 * joueur est suivie à chaque tick (phase montée, sommet ou descente, et atterrissage prévu) et affichée dans le HUD.
 *
 * <p>shortcut : la perle est un point (sa boîte de 0,25 n'est pas simulée), le départ est celui de 1.16+ (1.8.9 décale de 0,16 bloc),
 * le tirage aléatoire du lancer (environ 1 bloc à 60 ticks) n'est pas prévu, et un bloc sans collision absent de
 * {@link BlockView#passable} arrête la simulation trop tôt.
 */
@Supported(from = "1.8.9")
public final class PearlPhase extends Module {
    public static final double SPEED = 1.5;
    public static final double GRAVITY = 0.03;
    public static final double AIR_DRAG = 0.99;
    public static final double WATER_DRAG = 0.8;
    public static final int MAX_TICKS = 400;
    private static final int SUBSTEPS = 4;
    private static final McVersion INHERITS_MOMENTUM_SINCE = McVersion.parse("1.9");

    /** Où la perle atterrit : known faux si la simulation s'est arrêtée sur un chunk non chargé ou dans le vide. */
    public static final class Landing {
        public final Vec3 pos;
        public final int ticks;
        public final boolean known;

        Landing(Vec3 pos, int ticks, boolean known) {
            this.pos = pos;
            this.ticks = ticks;
            this.known = known;
        }
    }

    private int tracked = -1;
    private Vec3 previous;
    private Landing shown;
    private String phase = "";

    public PearlPhase() {
        super(Category.SPEEDRUN, "Prevoit l'atterrissage d'une perle d'ender (lancer simule ou perle en vol)", Capability.PLAYER, Capability.ENTITIES, Capability.BLOCKS,
                Capability.PRINT, Capability.COMMANDS);
    }

    /** Simule la perle depuis pos avec la vitesse motion (celle qu'elle applique au prochain tick), au plus maxTicks ticks. */
    public static Landing predict(Host host, Vec3 pos, Vec3 motion, int maxTicks) {
        Vec3 p = pos;
        Vec3 m = motion;
        for (int tick = 1; tick <= maxTicks; tick++) {
            Vec3 next = p.add(m);
            Vec3 free = p;
            boolean water = false;
            for (int s = 1; s <= SUBSTEPS; s++) {
                Vec3 q = p.lerp(next, s / (double) SUBSTEPS);
                BlockView b = host.block(BlockPos.containing(q));
                if (b == null) return new Landing(free, tick, false);
                if (!b.isPassable()) return new Landing(free, tick, true);
                water = b.id.endsWith("water");
                free = q;
            }
            m = m.scale(water ? WATER_DRAG : AIR_DRAG).add(0, -GRAVITY, 0);
            p = next;
            if (p.y < -64) return new Landing(p, tick, false);
        }
        return new Landing(p, maxTicks, false);
    }

    @Override
    protected void init() {
        command("pearl", "", args -> {
            PlayerView me = host().player();
            if (me == null) {
                print("hors partie");
                return;
            }
            Vec3 motion = me.rotation.toDirection().scale(SPEED);
            if (manager().version().isAtLeast(INHERITS_MOMENTUM_SINCE)) motion = motion.add(me.velocity.x, me.onGround ? 0 : me.velocity.y, me.velocity.z);
            Landing l = predict(host(), me.pos.add(0, me.eyeHeight - 0.1, 0), motion, MAX_TICKS);
            print("perle lancee maintenant : " + describe(l));
        });
    }

    @Override
    protected void onDisable() {
        tracked = -1;
        previous = null;
        shown = null;
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        EntityView pearl = null;
        if (me != null) {
            Vec3 hand = me.pos.add(0, me.eyeHeight, 0);
            for (EntityView e : host().entities()) {
                if (e.kind == EntityKind.ENDER_PEARL && (e.id == tracked || (tracked < 0 && e.pos.distanceTo(hand) < 3.0))) {
                    pearl = e;
                    break;
                }
            }
        }
        if (pearl == null) {
            onDisable();
            return;
        }
        Vec3 motion = pearl.velocity;
        if (motion.lengthSquared() < 1.0E-6) {
            // l'hôte ne simule pas la perle côté client : vitesse mesurée entre deux ticks, puis traînée et gravité du tick suivant
            motion = previous == null ? null : pearl.pos.subtract(previous).scale(AIR_DRAG).add(0, -GRAVITY, 0);
        }
        tracked = pearl.id;
        previous = pearl.pos;
        if (motion == null) return;
        phase = motion.y > 0.02 ? "montee" : (motion.y < -0.02 ? "descente" : "sommet");
        shown = predict(host(), pearl.pos, motion, MAX_TICKS);
    }

    @Override
    protected void render2D(Renderer2D renderer) {
        if (shown != null) renderer.drawText("Perle " + phase + " : " + describe(shown), 4, 4 + renderer.fontHeight() + 2, 0xFFFFFFFF, true);
    }

    private static String describe(Landing l) {
        String where = "x=" + Math.round(l.pos.x) + " y=" + Math.round(l.pos.y) + " z=" + Math.round(l.pos.z);
        return l.known ? "atterrit vers " + where + " dans " + l.ticks + " ticks" : "inconnu apres " + l.ticks + " ticks (chunk non charge ou vide), dernier point " + where;
    }
}
