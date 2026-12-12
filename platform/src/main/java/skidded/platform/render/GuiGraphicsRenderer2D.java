package skidded.platform.render;

//? if >=1.20 {
/*import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import skidded.core.render.Renderer2D;

// Moteur de rendu de 1.20 et apres : le GuiGraphics du rendu en cours est passe par le crochet. Sous 1.21.6 et apres il
// accumule des commandes que le jeu dessine en fin d'image : c'est la lecture des pixels en fin d'image qui le prouve.
public final class GuiGraphicsRenderer2D implements Renderer2D {
    private final GuiGraphics graphics;
    private final Font font;
    private final Window window;

    public GuiGraphicsRenderer2D(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        this.graphics = graphics;
        this.font = mc.font;
        this.window = mc.getWindow();
    }

    @Override
    public void fillRect(int x, int y, int width, int height, int argb) {
        graphics.fill(x, y, x + width, y + height, argb);
    }

    @Override
    public void drawText(String text, int x, int y, int argb, boolean shadow) {
        graphics.drawString(font, text, x, y, argb, shadow);
    }

    @Override
    public int textWidth(String text) {
        return font.width(text);
    }

    @Override
    public int fontHeight() {
        return font.lineHeight;
    }

    @Override
    public int guiWidth() {
        return window.getGuiScaledWidth();
    }

    @Override
    public int guiHeight() {
        return window.getGuiScaledHeight();
    }

    @Override
    public int guiScale() {
        return (int) Math.round(window.getGuiScale());
    }
}
*///?}
