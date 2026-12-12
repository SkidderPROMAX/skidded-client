package skidded.core.module.farm;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import skidded.core.math.BlockPos;
import skidded.core.math.Vec3;
import skidded.core.module.BlockView;
import skidded.core.module.Host;
import skidded.core.module.PlayerView;

/**
 * Ce que les modules de ferme savent de la terre : les cultures et l'âge où elles sont mûres, les semis que chaque sol accepte, et la
 * recherche du bloc le plus proche du joueur. Identifiants sans espace de noms, ceux que donnent les hôtes (« wheat », « farmland »).
 *
 * <p>shortcut : cinq cultures à âge (blé, carottes, pommes de terre, betteraves, verrues du Nether). Les pastèques, citrouilles, cannes et
 * cacaoyers ne sont pas dans la table ; les betteraves n'existent qu'à partir de 1.9, leur entrée est inerte avant.
 */
public final class Crops {
    private static final Map<String, Integer> RIPE = new HashMap<String, Integer>();
    private static final Set<String> FARMLAND_SEEDS = new HashSet<String>(Arrays.asList("wheat_seeds", "carrot", "potato", "beetroot_seeds"));
    private static final Set<String> SOUL_SAND_SEEDS = new HashSet<String>(Arrays.asList("nether_wart"));

    static {
        RIPE.put("wheat", 7);
        RIPE.put("carrots", 7);
        RIPE.put("potatoes", 7);
        RIPE.put("beetroots", 3);
        RIPE.put("nether_wart", 3);
    }

    private Crops() {
    }

    /** Une culture de la table, arrivée à son âge maximal. */
    public static boolean ripe(BlockView block) {
        Integer age = RIPE.get(block.id);
        return age != null && block.age >= age.intValue();
    }

    /** Les objets que ce sol accepte comme semis ; null si on n'y plante rien. */
    public static Set<String> seeds(String soilId) {
        if (soilId.equals("farmland")) return FARMLAND_SEEDS;
        if (soilId.equals("soul_sand")) return SOUL_SAND_SEEDS;
        return null;
    }

    /**
     * Le bloc le plus proche de l'oeil du joueur (centre du bloc, à moins de range blocs) qui passe le test, null s'il n'y en a pas. La
     * recherche couvre la couche des pieds, celle d'au-dessous et celle d'au-dessus ; un bloc que l'hôte ne connaît pas (chunk absent)
     * est ignoré.
     */
    public static BlockPos nearest(Host host, PlayerView me, double range, BiPredicate<BlockPos, BlockView> test) {
        Vec3 eye = me.eye();
        BlockPos feet = BlockPos.containing(me.pos);
        int reach = (int) Math.ceil(range);
        BlockPos best = null;
        double bestDistance = range * range;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    BlockPos pos = feet.offset(dx, dy, dz);
                    double distance = pos.center().subtract(eye).lengthSquared();
                    if (distance > bestDistance) continue;
                    BlockView block = host.block(pos);
                    if (block == null || !test.test(pos, block)) continue;
                    best = pos;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }
}
