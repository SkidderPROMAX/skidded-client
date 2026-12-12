package skidded.core.module.farm;

import skidded.core.module.ItemView;
import skidded.core.module.PlayerView;

/**
 * Which tool suits which block, read from the id of both ("oak_log", "iron_axe"). Used by AutoTool.
 *
 * <p>shortcut: name heuristic, not the game's hardness table. An unknown block gets the pickaxe; the material hierarchy is
 * netherite, diamond, iron, stone, gold, wood (gold is the fastest but least durable: it ranks after stone).
 */
public final class Tools {
    private static final String[] SHEARS = {"wool", "leaves", "cobweb", "web", "vine"};
    private static final String[] AXE = {"log", "wood", "planks", "chest", "barrel", "crafting_table", "bookshelf", "fence", "door", "sign",
            "ladder", "pumpkin", "melon", "mushroom", "note_block", "jukebox", "campfire", "lectern"};
    private static final String[] SHOVEL = {"dirt", "grass", "sand", "gravel", "clay", "snow", "soul_soil", "mycelium", "podzol", "farmland", "mud",
            "concrete_powder"};

    private Tools() {
    }

    /** "shears", "axe", "shovel" or "pickaxe": the tool that breaks this block fastest. */
    public static String kind(String blockId) {
        if (contains(SHEARS, blockId)) return "shears";
        if (blockId.startsWith("iron_") || blockId.equals("ender_chest")) return "pickaxe";   // iron door, Ender chest: not the axe
        if (contains(AXE, blockId)) return "axe";
        if (contains(SHOVEL, blockId) && !blockId.contains("sandstone") && !blockId.contains("brick")) return "shovel";   // sandstone and mud bricks: pickaxe
        return "pickaxe";
    }

    private static boolean contains(String[] parts, String id) {
        for (String part : parts) {
            if (id.contains(part)) return true;
        }
        return false;
    }

    /** The hotbar slot holding the best tool for this block, -1 if there is none. */
    public static int best(PlayerView me, String blockId) {
        String kind = kind(blockId);
        int best = -1;
        int bestRank = 0;
        for (int i = 0; i < 9; i++) {
            ItemView item = me.hotbar(i);
            int rank = item.isEmpty() ? 0 : rank(item.id, kind);
            if (rank > bestRank) {
                best = i;
                bestRank = rank;
            }
        }
        return best;
    }

    /** 0 if the item is not of this kind, otherwise its material: wood 1, gold 2, stone 3, iron 4, diamond 5, netherite 6 (shears: 1). */
    static int rank(String itemId, String kind) {
        if (kind.equals("shears")) return itemId.equals("shears") ? 1 : 0;
        if (!itemId.endsWith("_" + kind)) return 0;
        switch (itemId.substring(0, itemId.length() - kind.length() - 1)) {
            case "wooden": return 1;
            case "golden": return 2;
            case "stone": return 3;
            case "iron": return 4;
            case "diamond": return 5;
            case "netherite": return 6;
            default: return 0;
        }
    }
}
