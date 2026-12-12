package skidded.core.module;

import skidded.core.math.Vec3;

/** Une entité chargée, vivante, autre que le joueur local. */
public final class EntityView {
    public final int id;
    public final EntityKind kind;
    public final Vec3 pos;
    public final Vec3 velocity;
    public final double width;
    public final double height;
    public final double health;
    public final int hurtTime;
    public final boolean baby;
    public final boolean canBreed;
    public final boolean shearable;
    public final String name;

    public EntityView(int id, EntityKind kind, Vec3 pos, Vec3 velocity, double width, double height, double health, int hurtTime,
                      boolean baby, boolean canBreed, boolean shearable, String name) {
        this.id = id;
        this.kind = kind;
        this.pos = pos;
        this.velocity = velocity;
        this.width = width;
        this.height = height;
        this.health = health;
        this.hurtTime = hurtTime;
        this.baby = baby;
        this.canBreed = canBreed;
        this.shearable = shearable;
        this.name = name;
    }

    public Vec3 center() {
        return pos.add(0, height / 2, 0);
    }

    /** La même entité vue à une autre position (position prédite par LagCompensation). */
    public EntityView withPos(Vec3 newPos) {
        return new EntityView(id, kind, newPos, velocity, width, height, health, hurtTime, baby, canBreed, shearable, name);
    }
}
