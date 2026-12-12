package skidded.core.module;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Un bloc : l'identifiant sans espace de noms (« wheat »), et son âge de croissance quand il en a un (-1 sinon). */
public final class BlockView {
    public final String id;
    public final int age;

    public BlockView(String id, int age) {
        if (id == null) throw new IllegalArgumentException("identifiant requis");
        this.id = id;
        this.age = age;
    }

    public boolean isAir() {
        return id.equals("air") || id.equals("cave_air") || id.equals("void_air");
    }

    /** Blocs qu'un projectile ou un regard traverse (sans l'espace de noms), noms de 1.8.9 compris. Liste partielle : un bloc sans collision absent d'ici compte comme plein. */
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
