package skidded.platform;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import skidded.platform.host.ClientHost;

public final class SkiddedPlatform implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // le smoke ne lit ni n'ecrit de reglages : il ne doit rien laisser dans le dossier de config
        Path file = Boolean.getBoolean("skidded.smoke.exit") ? null : FabricLoader.getInstance().getConfigDir().resolve("skidded-platform.cfg");
        Platform.init(new ClientHost(), file);
        System.out.println("[skidded-smoke] init");
    }
}
