package skidded.core.module;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** A block: the id without namespace ("wheat"), and its growth age when it has one (-1 otherwise). */
public final class BlockView {
    public final String id;
    public final int age;

    public BlockView(String id, int age) {
        if (id == null) throw new IllegalArgumentException("id required");
        this.id = id;
        this.age = age;
    }

    public boolean isAir() {
        return id.equals("air") || id.equals("cave_air") || id.equals("void_air");
    }

    /** Blocks a projectile or a line of sight passes through (without namespace), 1.8.9 names included. Partial list: a collision-free block missing here counts as solid. */
    private static final Set<String> PASSABLE = new HashSet<String>(Arrays.asList("air", "cave_air", "void_air", "water", "lava", "flowing_water",
            "flowing_lava", "grass", "short_grass", "tall_grass", "tallgrass", "double_plant", "fern", "large_fern", "dead_bush", "deadbush", "vine", "torch",
            "wall_torch", "redstone_torch", "fire", "cobweb", "web", "poppy", "dandelion", "red_flower", "yellow_flower"));

    public boolean isPassable() {
        return passable(id);
    }

    public static boolean passable(String id) {
        return PASSABLE.contains(id.startsWith("minecraft:") ? id.substring(10) : id);
    }
}
