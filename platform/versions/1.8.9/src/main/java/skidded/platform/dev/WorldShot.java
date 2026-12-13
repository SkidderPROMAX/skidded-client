package skidded.platform.dev;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.gen.WorldGeneratorType;
import skidded.platform.Platform;

/**
 * Development only, off unless the game is started with -Dskidded.worldshot=true (gradle -Pskidded.worldshot): from the title screen,
 * creates a flat creative world, enables the cosmetics module, then takes screenshots (screenshots/skidded-*.png) of the avatar from
 * the front and the back, at rest and during emotes, and quits. 1.8.9 (Feather names) version.
 */
public final class WorldShot {
    private static final String[][] STEPS = {
        // camera, command, ticks to wait after it, screenshot name
        {"front", "", "40", "rest_front"},
        {"back", "", "20", "rest_back"},
        {"front", ".emote wave", "22", "wave"},
        {"front", ".emote clap", "20", "clap"},
        {"front", ".emote cheer", "20", "cheer"},
        {"back", ".emote robot", "25", "robot_back"},
        {"front", ".emote shuffle", "18", "shuffle"},
        {"front", ".emote bow", "24", "bow"},
        {"front", ".emote stop", "20", "after_stop"},
    };
    private static int stage = -1;
    private static int wait;
    private static int step;

    private WorldShot() {
    }

    public static void tick(Minecraft mc) {
        if (!Boolean.getBoolean("skidded.worldshot")) return;
        if (stage == -1 && mc.screen instanceof TitleScreen) {
            stage = 0;
            mc.options.pauseOnUnfocus = false;
            String name = "skidded-worldshot-" + System.currentTimeMillis();
            mc.startGame(name, name, new WorldSettings(0L, WorldSettings.GameMode.CREATIVE, false, false, WorldGeneratorType.FLAT).enableCommands());
            System.out.println("[skidded-worldshot] creating the world");
            return;
        }
        if (stage == 0 && mc.player != null && mc.world != null && mc.screen == null) {
            stage = 1;
            wait = 60;   // chunks and skin
            String refused = Platform.manager().enable("Cosmetics");
            System.out.println("[skidded-worldshot] in the world, cosmetics " + (refused == null ? "enabled" : "refused: " + refused));
            mc.options.hideGui = true;
            return;
        }
        if (stage != 1) return;
        mc.options.pauseOnUnfocus = false;   // the window is not focused during a test: no pause menu over the screenshots
        if (mc.screen != null) mc.openScreen(null);
        if (--wait > 0) return;
        if (step > 0) {
            String name = "skidded-" + STEPS[step - 1][3] + ".png";
            Screenshot.take(mc.gameDir, name, mc.width, mc.height, mc.getRenderTarget());
            System.out.println("[skidded-worldshot] screenshot " + name);
        }
        if (step == STEPS.length) {
            stage = 2;
            System.out.println("[skidded-worldshot] done");
            mc.stop();
            return;
        }
        String[] s = STEPS[step++];
        mc.options.perspective = s[0].equals("front") ? 2 : 1;
        if (!s[1].isEmpty()) Platform.command(s[1]);
        wait = Integer.parseInt(s[2]);
    }
}
