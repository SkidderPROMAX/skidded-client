package skidded.core.module;

import skidded.core.math.Rotation;
import skidded.core.math.Vec3;

/** The local player's state at one instant: a value, not a reference into the game. */
public final class PlayerView {
    public final Vec3 pos;
    public final Rotation rotation;
    public final Vec3 velocity;
    public final boolean onGround;
    public final boolean inWater;
    public final boolean sprinting;
    public final boolean sneaking;
    public final double health;
    public final int food;
    public final double eyeHeight;
    public final int selectedSlot;
    public final Dimension dimension;
    private final ItemView[] hotbar;

    /** hotbar: the nine hotbar slots, ItemView.EMPTY for an empty slot. */
    public PlayerView(Vec3 pos, Rotation rotation, Vec3 velocity, boolean onGround, boolean inWater, boolean sprinting,
                      boolean sneaking, double health, int food, double eyeHeight, int selectedSlot, Dimension dimension,
                      ItemView[] hotbar) {
        if (hotbar == null || hotbar.length != 9) throw new IllegalArgumentException("the hotbar has nine slots");
        this.pos = pos;
        this.rotation = rotation;
        this.velocity = velocity;
        this.onGround = onGround;
        this.inWater = inWater;
        this.sprinting = sprinting;
        this.sneaking = sneaking;
        this.health = health;
        this.food = food;
        this.eyeHeight = eyeHeight;
        this.selectedSlot = selectedSlot;
        this.dimension = dimension;
        this.hotbar = hotbar.clone();
    }

    public ItemView hotbar(int slot) {
        return hotbar[slot];
    }

    public ItemView held() {
        return hotbar[selectedSlot];
    }

    /** Eye position: the feet plus the eye height the host gives (it changes when the player sneaks). */
    public Vec3 eye() {
        return pos.add(0, eyeHeight, 0);
    }
}
