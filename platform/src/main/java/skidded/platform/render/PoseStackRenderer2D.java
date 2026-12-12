package skidded.platform.render;

//? if >=1.16 <1.20 {
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiComponent;
import skidded.core.render.Renderer2D;

// Moteur de rendu de 1.16 a 1.19 : la pile de matrices (PoseStack) du rendu en cours est passee par le crochet.
public final class PoseStackRenderer2D implements Renderer2D {
    private final PoseStack pose;
    private final Font font;
    private final Window window;

    public PoseStackRenderer2D(PoseStack pose) {
        Minecraft mc = Minecraft.getInstance();
        this.pose = pose;
        this.font = mc.font;
        this.window = mc.getWindow();
    }

    @Override
    public void fillRect(int x, int y, int width, int height, int argb) {
        GuiComponent.fill(pose, x, y, x + width, y + height, argb);
    }

    @Override
    public void drawText(String text, int x, int y, int argb, boolean shadow) {
        if (shadow) font.drawShadow(pose, text, x, y, argb);
        else font.draw(pose, text, x, y, argb);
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
//?}
