package skidded.core.module;

import java.util.List;
import skidded.core.math.Boxes;
import skidded.core.math.BlockPos;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;

/** Choix de cibles pour les modules de combat : qui est une cible, qui est sous le regard, qui est dans le champ de vision. */
public final class Targets {
    /** Marge ajoutée à la boîte d'une entité pour la viser (celle du jeu : 0,1 bloc). */
    public static final double MARGIN = 0.1;

    private Targets() {
    }

    /** Un joueur ou un monstre encore en vie. */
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
     * La cible la plus proche que le regard touche à moins de max blocs, sans bloc plein entre les deux ; null sinon. Une case dont le
     * bloc est inconnu compte comme pleine : dans le doute, on ne vise pas.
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

    /** La cible la plus proche (du centre à l'oeil) à moins de range blocs et à moins de fov/2 degrés du regard ; null sinon. */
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

    /** Une cible à moins de range blocs, où qu'elle soit (SwordBlock, XpFarmLoop). */
    public static boolean anyWithin(PlayerView me, List<EntityView> entities, double range) {
        Vec3 eye = me.eye();
        for (EntityView e : entities) {
            if (hostile(e) && e.center().distanceTo(eye) <= range) return true;
        }
        return false;
    }
}
