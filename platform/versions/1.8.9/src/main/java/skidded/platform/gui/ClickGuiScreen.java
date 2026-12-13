package skidded.platform.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import skidded.platform.Platform;
import skidded.platform.render.LegacyRenderer2D;

/**
 * The click GUI screen of 1.8.9 (Feather names, LWJGL 2): it only forwards the frame, the mouse and the keys to the core GUI through
 * {@link Platform}. Right Shift opens it (read at each client tick) and closes it; it never pauses a singleplayer game.
 */
public final class ClickGuiScreen extends Screen {
    /** End of a client tick: Right Shift opens the GUI when no other screen is open (not in a chat or inventory). */
    public static void tick(Minecraft mc) {
        if (Platform.guiKey(Keyboard.isKeyDown(Keyboard.KEY_RSHIFT), mc.screen != null)) mc.openScreen(new ClickGuiScreen());
    }

    @Override
    public boolean shouldPauseGame() {
        return false;
    }

    @Override
    public void removed() {
        Platform.guiClosed();
    }

    @Override
    public void render(int mouseX, int mouseY, float partial) {
        if (!Platform.guiRender(new LegacyRenderer2D(), mouseX, mouseY)) minecraft.openScreen(null);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        Platform.guiClick(mouseX, mouseY, button);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int button) {
        Platform.guiRelease(mouseX, mouseY, button);
    }

    @Override
    public void handleMouse() {
        super.handleMouse();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int x = Mouse.getEventX() * width / minecraft.width;
            int y = height - Mouse.getEventY() * height / minecraft.height - 1;
            Platform.guiScroll(x, y, wheel);
        }
    }

    @Override
    protected void keyPressed(char c, int key) {
        if (key == Keyboard.KEY_RSHIFT) {
            minecraft.openScreen(null);
            return;
        }
        String name = Keyboard.getKeyName(key);
        if ("RETURN".equals(name) || "NUMPADENTER".equals(name)) name = "ENTER";
        if (Platform.guiKeyPressed(name)) return;
        if (key == Keyboard.KEY_ESCAPE) {
            minecraft.openScreen(null);
            return;
        }
        if (c >= ' ') Platform.guiChar(c);
    }
}
