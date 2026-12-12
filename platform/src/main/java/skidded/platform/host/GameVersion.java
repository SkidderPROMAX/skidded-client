package skidded.platform.host;

import net.fabricmc.loader.api.FabricLoader;

/** The Minecraft version that is running, as the loader declares it ("1.16.5"): the game's truth, not the build's. */
public final class GameVersion {
    private GameVersion() {
    }

    public static String current() {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .orElseThrow(() -> new IllegalStateException("the loader has no minecraft container"))
                .getMetadata().getVersion().getFriendlyString();
    }
}
