package skidded.platform.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import skidded.core.render.Renderer2D;

/**
 * Moteur de rendu de 1.8.9 : fonction fixe, l'état OpenGL est global (rien à passer depuis le crochet). Rectangle par
 * GuiElement.fill (drawRect), texte par TextRenderer (FontRenderer).
 */
public final class LegacyRenderer2D implements Renderer2D {
    private final TextRenderer font;
    private final Window window;

    public LegacyRenderer2D() {
        Minecraft mc = Minecraft.getInstance();
        this.font = mc.textRenderer;
        this.window = new Window(mc);
    }

    @Override
    public void fillRect(int x, int y, int width, int height, int argb) {
        GuiElement.fill(x, y, x + width, y + height, argb);
    }

    @Override
    public void drawText(String text, int x, int y, int argb, boolean shadow) {
        if (shadow) font.drawWithShadow(text, x, y, argb);
        else font.draw(text, x, y, argb);
    }

    @Override
    public int textWidth(String text) {
        return font.getWidth(text);
    }

    @Override
    public int fontHeight() {
        return font.fontHeight;
    }

    @Override
    public int guiWidth() {
        return (int) window.getScaledWidth();
    }

    @Override
    public int guiHeight() {
        return (int) window.getScaledHeight();
    }

    @Override
    public int guiScale() {
        return window.getScale();
    }
}
