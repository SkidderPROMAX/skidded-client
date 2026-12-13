package skidded.platform.gui;

//? if >=1.16 {
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
//? if >=1.21.9 {
/*import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
*///?}
//? if >=1.20 {
/*import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import skidded.platform.render.GuiGraphicsRenderer2D;
*///?} else {
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.network.chat.TextComponent;
import skidded.platform.render.PoseStackRenderer2D;
//?}
import skidded.platform.Platform;

/**
 * The click GUI screen of the Mojang-named versions (1.16 to 1.21): it only forwards the frame, the mouse and the keys to the core GUI
 * through {@link Platform}. Right Shift opens it (read at each client tick) and closes it; it never pauses a singleplayer game.
 */
public final class ClickGuiScreen extends Screen {
    private static final int RIGHT_SHIFT = 344;   // GLFW_KEY_RIGHT_SHIFT

    public ClickGuiScreen() {
        //? if >=1.20 {
        /*super(Component.literal("Skidded"));
        *///?} else {
        super(new TextComponent("Skidded"));
        //?}
    }

    /** End of a client tick: Right Shift opens the GUI when no other screen is open (not in a chat or inventory). */
    public static void tick(Minecraft mc) {
        //? if >=1.21.9 {
        /*boolean down = InputConstants.isKeyDown(mc.getWindow(), RIGHT_SHIFT);
        *///?} else {
        boolean down = InputConstants.isKeyDown(mc.getWindow().getWindow(), RIGHT_SHIFT);
        //?}
        if (Platform.guiKey(down, mc.screen != null)) mc.setScreen(new ClickGuiScreen());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        Platform.guiClosed();
    }

    //? if >=1.20 {
    /*@Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        if (!Platform.guiRender(new GuiGraphicsRenderer2D(graphics), mouseX, mouseY)) onClose();
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
        // the GUI draws its own shade over the world: no blur, no menu background
    }
    *///?} else {
    @Override
    public void render(PoseStack pose, int mouseX, int mouseY, float partial) {
        if (!Platform.guiRender(new PoseStackRenderer2D(pose), mouseX, mouseY)) onClose();
    }
    //?}

    //? if >=1.21.9 {
    /*@Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        Platform.guiClick((int) event.x(), (int) event.y(), event.button());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        Platform.guiRelease((int) event.x(), (int) event.y(), event.button());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == RIGHT_SHIFT) {
            onClose();
            return true;
        }
        return Platform.guiKeyPressed(Platform.glfwKeyName(event.key())) || super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        for (char c : Character.toChars(event.codepoint())) Platform.guiChar(c);
        return true;
    }
    *///?} else {
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        Platform.guiClick((int) mouseX, (int) mouseY, button);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        Platform.guiRelease((int) mouseX, (int) mouseY, button);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == RIGHT_SHIFT) {
            onClose();
            return true;
        }
        return Platform.guiKeyPressed(Platform.glfwKeyName(key)) || super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        Platform.guiChar(c);
        return true;
    }
    //?}

    //? if >=1.20 {
    /*@Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Platform.guiScroll((int) mouseX, (int) mouseY, scrollY);
        return true;
    }
    *///?} else {
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        Platform.guiScroll((int) mouseX, (int) mouseY, amount);
        return true;
    }
    //?}
}
//?}
