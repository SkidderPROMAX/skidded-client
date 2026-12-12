package skidded.core.cosmetics;

/**
 * What the cosmetics module reads and sets on the player side, without touching Minecraft: the local player's state and the replacement
 * of the vanilla model. One implementation per version family, written with the first real render (Lot 1). Render thread only.
 */
public interface ModelBridge {
    /** Fills in the local player's state for this frame; false if there is no player (menu, loading). Creates no object. */
    boolean readLocal(AvatarState out, float partialTick);

    /**
     * Replaces (true) or restores (false) the local player's vanilla model: head, body, arms, legs and skin layer. The cape, elytra,
     * armor and held item are still drawn by the game, attached to the module's bones.
     */
    void replaceVanilla(boolean replace);

    /** The current dimension ("overworld", "the_nether", "the_end"), or an empty string outside a game. */
    String dimension();

    /** The bridge that reads nothing: no player. */
    ModelBridge NONE = new ModelBridge() {
        @Override
        public boolean readLocal(AvatarState out, float partialTick) {
            return false;
        }

        @Override
        public void replaceVanilla(boolean replace) {
        }

        @Override
        public String dimension() {
            return "";
        }
    };
}
