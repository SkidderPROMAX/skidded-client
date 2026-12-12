package skidded.platform;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import skidded.platform.host.ClientHost;

public final class SkiddedPlatform implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // the smoke neither reads nor writes settings: it must leave nothing in the config folder
        Path file = Boolean.getBoolean("skidded.smoke.exit") ? null : FabricLoader.getInstance().getConfigDir().resolve("skidded-platform.cfg");
        Platform.init(new ClientHost(), file);
        System.out.println("[skidded-smoke] init");
    }
}
