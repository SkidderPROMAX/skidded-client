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
 * What the farm modules know about the land: the crops and the age at which they are ripe, the seeds each soil accepts, and the
 * search for the block nearest to the player. Ids without namespace, as the hosts give them ("wheat", "farmland").
 *
 * <p>shortcut: five age-based crops (wheat, carrots, potatoes, beetroots, Nether wart). Melons, pumpkins, sugar cane and
 * cocoa are not in the table; beetroots only exist from 1.9, so their entry is inert before that.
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

    /** A crop from the table, at its maximum age. */
    public static boolean ripe(BlockView block) {
        Integer age = RIPE.get(block.id);
        return age != null && block.age >= age.intValue();
    }

    /** The items this soil accepts as seeds; null if nothing is planted there. */
    public static Set<String> seeds(String soilId) {
        if (soilId.equals("farmland")) return FARMLAND_SEEDS;
        if (soilId.equals("soul_sand")) return SOUL_SAND_SEEDS;
        return null;
    }

    /**
     * The block nearest to the player's eye (block center, within range blocks) that passes the test, null if there is none. The
     * search covers the feet layer, the one below and the one above; a block the host does not know (missing chunk)
     * is ignored.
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
