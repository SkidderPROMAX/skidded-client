package skidded.core.module.farm;

import skidded.core.module.ItemView;
import skidded.core.module.PlayerView;

/**
 * Quel outil convient à quel bloc, lu à l'identifiant des deux (« oak_log », « iron_axe »). Sert à AutoTool.
 *
 * <p>shortcut : heuristique sur le nom, pas la table de dureté du jeu. Un bloc inconnu reçoit la pioche ; la hiérarchie des matériaux est
 * netherite, diamant, fer, pierre, or, bois (l'or est le plus rapide mais le moins durable : il passe après la pierre).
 */
public final class Tools {
    private static final String[] SHEARS = {"wool", "leaves", "cobweb", "web", "vine"};
    private static final String[] AXE = {"log", "wood", "planks", "chest", "barrel", "crafting_table", "bookshelf", "fence", "door", "sign",
            "ladder", "pumpkin", "melon", "mushroom", "note_block", "jukebox", "campfire", "lectern"};
    private static final String[] SHOVEL = {"dirt", "grass", "sand", "gravel", "clay", "snow", "soul_soil", "mycelium", "podzol", "farmland", "mud",
            "concrete_powder"};

    private Tools() {
    }

    /** « shears », « axe », « shovel » ou « pickaxe » : l'outil qui casse ce bloc le plus vite. */
    public static String kind(String blockId) {
        if (contains(SHEARS, blockId)) return "shears";
        if (blockId.startsWith("iron_") || blockId.equals("ender_chest")) return "pickaxe";   // porte de fer, coffre d'Ender : pas à la hache
        if (contains(AXE, blockId)) return "axe";
        if (contains(SHOVEL, blockId) && !blockId.contains("sandstone") && !blockId.contains("brick")) return "shovel";   // grès et briques de boue : pioche
        return "pickaxe";
    }

    private static boolean contains(String[] parts, String id) {
        for (String part : parts) {
            if (id.contains(part)) return true;
        }
        return false;
    }

    /** La case de la barre qui tient le meilleur outil pour ce bloc, -1 s'il n'y en a pas. */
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

    /** 0 si l'objet n'est pas de cette sorte, sinon son matériau : bois 1, or 2, pierre 3, fer 4, diamant 5, netherite 6 (les cisailles : 1). */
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
