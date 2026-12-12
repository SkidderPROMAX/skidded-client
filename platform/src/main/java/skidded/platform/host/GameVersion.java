package skidded.platform.host;

import net.fabricmc.loader.api.FabricLoader;

/** La version de Minecraft qui tourne, telle que le loader la déclare (« 1.16.5 ») : la vérité du jeu, pas celle du build. */
public final class GameVersion {
    private GameVersion() {
    }

    public static String current() {
        return FabricLoader.getInstance().getModContainer("minecraft")
                .orElseThrow(() -> new IllegalStateException("le loader n'a pas de conteneur minecraft"))
                .getMetadata().getVersion().getFriendlyString();
    }
}
