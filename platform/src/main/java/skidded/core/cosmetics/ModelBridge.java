package skidded.core.cosmetics;

/**
 * Ce que le module cosmétique lit et règle côté joueur, sans toucher à Minecraft : l'état du joueur local et le remplacement du modèle
 * vanilla. Une implémentation par famille de versions, écrite avec le premier rendu réel (Lot 1). Fil de rendu seulement.
 */
public interface ModelBridge {
    /** Remplit l'état du joueur local pour cette image ; faux s'il n'y a pas de joueur (menu, chargement). Ne crée aucun objet. */
    boolean readLocal(AvatarState out, float partialTick);

    /**
     * Remplace (vrai) ou rend (faux) le modèle vanilla du joueur local : tête, corps, bras, jambes et calque de peau. La cape, l'élytre,
     * l'armure et l'objet tenu continuent d'être dessinés par le jeu, accrochés aux os du module.
     */
    void replaceVanilla(boolean replace);

    /** La dimension courante (« overworld », « the_nether », « the_end »), ou une chaîne vide hors partie. */
    String dimension();

    /** Le pont qui ne lit rien : pas de joueur. */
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
