package skidded.core.module;

import java.util.List;
import skidded.core.math.Boxes;
import skidded.core.math.BlockPos;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;

/** Target selection for combat modules: who is a target, who is under the crosshair, who is in the field of view. */
public final class Targets {
    /** Margin added to an entity's box when aiming at it (the game's own: 0.1 block). */
    public static final double MARGIN = 0.1;

    private Targets() {
    }

    /** A player or a monster that is still alive. */
    public static boolean hostile(EntityView e) {
        return (e.kind == EntityKind.PLAYER || e.kind == EntityKind.MONSTER) && e.health > 0;
    }

    private static Vec3 min(EntityView e) {
        return new Vec3(e.pos.x - e.width / 2 - MARGIN, e.pos.y - MARGIN, e.pos.z - e.width / 2 - MARGIN);
    }

    private static Vec3 max(EntityView e) {
        return new Vec3(e.pos.x + e.width / 2 + MARGIN, e.pos.y + e.height + MARGIN, e.pos.z + e.width / 2 + MARGIN);
    }

    /**
     * The nearest target the line of sight hits within max blocks, with no solid block in between; null otherwise. A cell whose
     * block is unknown counts as solid: when in doubt, do not aim.
     */
    public static EntityView onRay(Host host, PlayerView me, List<EntityView> entities, double max) {
        Vec3 eye = me.eye();
        Vec3 dir = me.rotation.toDirection();
        EntityView best = null;
        double bestDistance = max;
        for (EntityView e : entities) {
            if (!hostile(e)) continue;
            double t = Boxes.rayHit(eye, dir, min(e), max(e));
            if (t >= 0 && t <= bestDistance && clear(host, eye, dir, t)) {
                best = e;
                bestDistance = t;
            }
        }
        return best;
    }

    private static boolean clear(Host host, Vec3 eye, Vec3 dir, double distance) {
        for (double s = 0.25; s < distance; s += 0.25) {
            BlockView b = host.block(BlockPos.containing(eye.add(dir.scale(s))));
            if (b == null || !b.isPassable()) return false;
        }
        return true;
    }

    /** The nearest target (center to eye) within range blocks and within fov/2 degrees of the line of sight; null otherwise. */
    public static EntityView inCone(PlayerView me, List<EntityView> entities, double range, double fov) {
        Vec3 eye = me.eye();
        EntityView best = null;
        double bestDistance = range;
        for (EntityView e : entities) {
            if (!hostile(e)) continue;
            Vec3 to = e.center().subtract(eye);
            double d = to.length();
            if (d > bestDistance || me.rotation.angleTo(Rotation.fromDirection(to)) > fov / 2) continue;
            best = e;
            bestDistance = d;
        }
        return best;
    }

    /** A target within range blocks, wherever it is (SwordBlock, XpFarmLoop). */
    public static boolean anyWithin(PlayerView me, List<EntityView> entities, double range) {
        Vec3 eye = me.eye();
        for (EntityView e : entities) {
            if (hostile(e) && e.center().distanceTo(eye) <= range) return true;
        }
        return false;
    }
}
