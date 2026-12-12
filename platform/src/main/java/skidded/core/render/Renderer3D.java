package skidded.core.render;

import skidded.core.math.Vec3;

/**
 * 3D drawing in the world, in world coordinates. Contract only: no host implements it before P4 (the 3D render engine
 * of each version family), and no module depends on it. An ESP, a trace or an entity name goes through here or does not exist.
 */
public interface Renderer3D {
    void line(Vec3 from, Vec3 to, int argb);

    void box(Vec3 min, Vec3 max, int argb);
}
