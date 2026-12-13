package skidded.core.cosmetics;

/** The local player's state for one frame, filled by the {@link ModelBridge} into a reused object: no allocation per frame. */
public final class AvatarState {
    /** Interpolated player position (feet), in blocks. */
    public double x, y, z;
    /** Degrees: body yaw, head yaw, head pitch. */
    public float bodyYaw, headYaw, headPitch;
    /** The game's limb swing (phase and amplitude), used to time the walk. */
    public float limbSwing, limbSwingAmount;
    /** Ticks left in the hurt animation (0 = none). */
    public int hurtTime;
    /** The skin uses the slim arms (3 px, like Alex): the avatar takes its _slim model variant. */
    public boolean slim;
    public boolean sneaking, sprinting, swimming, gliding, onGround, inWater, usingItem, firstPerson;
    /** The dimension ("overworld", "the_nether", "the_end"): a change resyncs auras and skybox. */
    public String dimension = "";
    public float partialTick;
}
