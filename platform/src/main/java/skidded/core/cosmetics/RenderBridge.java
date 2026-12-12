package skidded.core.cosmetics;

/**
 * Everything the cosmetics module asks of the game's render engine, nothing else: the business code (model, animations, auras, effects,
 * skybox) never calls Minecraft, it calls this bridge. One implementation per version family, written with the first real render
 * (Lot 1) which adjusts this contract. Render thread only.
 *
 * <p>GL state isolation: every drawing section sits between {@link #begin()} and {@link #end()}, and {@code end()} restores exactly
 * what {@code begin()} found (blend, depth, culling, lighting, bound texture, program, matrices), even when the drawing
 * threw an exception: {@link SafeRender} enforces it. Compatible with shaders (Iris, OptiFine) active or not: the bridge neither installs nor reads
 * any game program.
 */
public interface RenderBridge {
    /** Additive drawing (glows, auras, particles). */
    int ADDITIVE = 1;
    /** Without the game's lighting: the texture color as is. */
    int UNLIT = 2;

    /** Saves the GL state and opens a drawing section. */
    void begin();

    /** Restores the state saved by {@link #begin()}. */
    void end();

    /** Loads a PNG texture under this identifier (or finds it again); returns an opaque handle, 0 if unavailable. Rare: at load time, never per frame. */
    int texture(String id, byte[] png);

    /**
     * A single draw call: indexCount indices in idx over the vertices of pos (x, y, z), nrm (x, y, z) and uv (u, v); model is a
     * column-major 4x4 matrix, from model space to camera space; flags: {@link #ADDITIVE}, {@link #UNLIT}.
     */
    void draw(float[] pos, float[] nrm, float[] uv, short[] idx, int indexCount, int texture, float[] model, int flags);

    /** Draw calls since the last {@link #resetCounters()}: the budget of 12 per avatar is measured here. */
    int drawCalls();

    void resetCounters();

    /** The bridge that draws nothing: the module works without rendering (tests, version without a bridge). */
    RenderBridge NONE = new RenderBridge() {
        @Override
        public void begin() {
        }

        @Override
        public void end() {
        }

        @Override
        public int texture(String id, byte[] png) {
            return 0;
        }

        @Override
        public void draw(float[] pos, float[] nrm, float[] uv, short[] idx, int indexCount, int texture, float[] model, int flags) {
        }

        @Override
        public int drawCalls() {
            return 0;
        }

        @Override
        public void resetCounters() {
        }
    };
}
