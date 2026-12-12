package skidded.platform.render;

import java.nio.ByteBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import skidded.core.render.PixelGrid;

/**
 * Pixels du tampon d'image avant (celui qui est affiché), lus d'un coup avec glReadPixels. Commun aux cinq versions :
 * org.lwjgl.opengl.GL11 a la même signature sous LWJGL 2 (1.8.9) et LWJGL 3 (1.16 à 1.21). À appeler juste avant l'échange des
 * tampons, une fois l'image complète (après la copie du tampon principal vers la fenêtre).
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

    /** glReadPixels part du bas de l'image : la ligne 0 de la grille est la dernière ligne lue. */
    @Override
    public int rgb(int x, int y) {
        int i = ((height - 1 - y) * width + x) * 4;
        return (rgba.get(i) & 0xFF) << 16 | (rgba.get(i + 1) & 0xFF) << 8 | (rgba.get(i + 2) & 0xFF);
    }
}
