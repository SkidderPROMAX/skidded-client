package skidded.platform.render;

import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import skidded.core.render.PixelGrid;

/**
 * Pixels of the front framebuffer (the one that is displayed), read in one go with glReadPixels. Shared by all five versions:
 * org.lwjgl.opengl.GL11 has the same signature under LWJGL 2 (1.8.9) and LWJGL 3 (1.16 to 1.21). To be called just before the
 * buffer swap, once the frame is complete (after the main framebuffer is copied to the window).
 */
public final class FramebufferReader implements PixelGrid {
    private final int width;
    private final int height;
    private final ByteBuffer rgba;

    public FramebufferReader(int width, int height) {
        this.width = width;
        this.height = height;
        this.rgba = BufferUtils.createByteBuffer(width * height * 4);
        int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, 0);
        GL11.glReadBuffer(GL11.GL_BACK);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, rgba);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    /** glReadPixels starts from the bottom of the image: row 0 of the grid is the last row read. */
    @Override
    public int rgb(int x, int y) {
        int i = ((height - 1 - y) * width + x) * 4;
        return (rgba.get(i) & 0xFF) << 16 | (rgba.get(i + 1) & 0xFF) << 8 | (rgba.get(i + 2) & 0xFF);
    }
}
