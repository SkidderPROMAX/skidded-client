package skidded.platform.dev;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import skidded.platform.Platform;

/**
 * Development only, off unless the game is started with -Dskidded.worldshot=true (gradle -Pskidded.worldshot): from the title screen,
 * creates a flat creative world, enables the cosmetics module, then takes screenshots (screenshots/skidded-*.png) of the avatar from
 * the front and the back, at rest and during emotes, and quits. The first test of the client inside a world.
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
            mc.options.pauseOnLostFocus = false;
            WorldDataConfiguration data = WorldDataConfiguration.DEFAULT;
            LevelSettings settings = new LevelSettings("skidded-worldshot", GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), data);
            mc.createWorldOpenFlows().createFreshLevel("skidded-worldshot-" + System.currentTimeMillis(), settings, new WorldOptions(0L, false, false),
                    registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            System.out.println("[skidded-worldshot] creating the world");
            return;
        }
        if (stage == 0 && mc.player != null && mc.level != null && mc.screen == null) {
            stage = 1;
            wait = 60;   // chunks and skin
            String refused = Platform.manager().enable("Cosmetics");
            System.out.println("[skidded-worldshot] in the world, cosmetics " + (refused == null ? "enabled" : "refused: " + refused));
            mc.options.hideGui = true;
            return;
        }
        if (stage != 1) return;
        mc.options.pauseOnLostFocus = false;   // the window is not focused during a test: no pause menu over the screenshots
        if (mc.screen != null) mc.setScreen(null);
        if (--wait > 0) return;
        if (step > 0) {
            String name = "skidded-" + STEPS[step - 1][3] + ".png";
            Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> { });
            System.out.println("[skidded-worldshot] screenshot " + name);
        }
        if (step == STEPS.length) {
            stage = 2;
            System.out.println("[skidded-worldshot] done");
            mc.stop();
            return;
        }
        String[] s = STEPS[step++];
        mc.options.setCameraType(s[0].equals("front") ? CameraType.THIRD_PERSON_FRONT : CameraType.THIRD_PERSON_BACK);
        if (!s[1].isEmpty()) Platform.command(s[1]);
        wait = Integer.parseInt(s[2]);
    }
}
