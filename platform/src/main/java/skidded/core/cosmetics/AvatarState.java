package skidded.core.cosmetics;

/** L'état du joueur local pour une image, rempli par le {@link ModelBridge} dans un objet réutilisé : aucune allocation par image. */
public final class AvatarState {
    /** Position interpolée du joueur (pieds), en blocs. */
    public double x, y, z;
    /** Degrés : lacet du corps, lacet de la tête, tangage de la tête. */
    public float bodyYaw, headYaw, headPitch;
    /** Balancement des membres du jeu (phase et amplitude), pour caler la marche. */
    public float limbSwing, limbSwingAmount;
    /** Ticks restants de l'animation de dégâts (0 = aucune). */
    public int hurtTime;
    public boolean sneaking, sprinting, swimming, gliding, onGround, inWater, usingItem, firstPerson;
    /** La dimension (« overworld », « the_nether », « the_end ») : un changement resynchronise auras et skybox. */
    public String dimension = "";
    public float partialTick;
}
