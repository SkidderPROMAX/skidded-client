package skidded.core.module;

import skidded.core.math.Rotation;
import skidded.core.math.Vec3;

/** L'état du joueur local à un instant : une valeur, pas une référence vers le jeu. */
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

    /** hotbar : les neuf cases de la barre d'objets, ItemView.EMPTY pour une case vide. */
    public PlayerView(Vec3 pos, Rotation rotation, Vec3 velocity, boolean onGround, boolean inWater, boolean sprinting,
                      boolean sneaking, double health, int food, double eyeHeight, int selectedSlot, Dimension dimension,
                      ItemView[] hotbar) {
        if (hotbar == null || hotbar.length != 9) throw new IllegalArgumentException("la barre d'objets a neuf cases");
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

    /** Position des yeux : les pieds plus la hauteur des yeux que donne l'hote (elle change quand le joueur s'accroupit). */
    public Vec3 eye() {
        return pos.add(0, eyeHeight, 0);
    }
}
