package skidded.core.module.misc;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import skidded.core.config.Setting;
import skidded.core.discord.DiscordIpc;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Discord Rich Presence: "Playing Skidded Client", the Minecraft version, where the player is and how many modules run,
 * with the elapsed time and a download button. Needs the Discord desktop client on the same machine; without it, the module waits and retries. Off by
 * default: it tells the player's Discord friends what they are doing.
 */
@Supported(from = "1.8.9")
public final class DiscordPresence extends Module {
    /** The "Skidded Client" application of the Discord developer portal: its name is the one Discord shows. */
    public static final String APP_ID = "1581603648566468640";
    /** Art asset key of the logo in that application. */
    public static final String IMAGE = "skidded";
    /** The button under the presence (Discord shows it to the others, not on the player's own profile). */
    public static final String DOWNLOAD_URL = "https://github.com/SkidderPROMAX/skidded-client/releases/latest";

    private final DiscordIpc.Connector connector;
    /** True with the real Discord: then the smoke and the tests (no data folder) never reach it. */
    private final boolean system;
    private Setting<String> appId;
    private DiscordIpc ipc;
    private DiscordIpc.Status reported;
    private long startSeconds;

    public DiscordPresence() {
        this(DiscordIpc.system(), true);
    }

    /** With another way to reach Discord (the checks use an in-memory one). */
    public DiscordPresence(DiscordIpc.Connector connector) {
        this(connector, false);
    }

    private DiscordPresence(DiscordIpc.Connector connector, boolean system) {
        super(Category.MISC, "Discord status: Skidded Client, the version and the location (requires Discord running on the machine)");
        this.connector = connector;
        this.system = system;
    }

    @Override
    protected void init() {
        appId = setting(Setting.string("discordpresence.app_id", APP_ID));
    }

    @Override
    protected void onEnable() {
        // The smoke self-test enables every module on the real game: it must not publish a presence on the player's account.
        if (system && dataDir() == null) return;
        String id = appId.get().trim();
        if (!DiscordIpc.validAppId(id)) throw new IllegalStateException("invalid discordpresence.app_id (" + (id.isEmpty() ? "empty" : id) + ")");
        startSeconds = System.currentTimeMillis() / 1000L;
        reported = null;
        ipc = new DiscordIpc(id, connector);
        ipc.update(activity());
        ipc.start();
    }

    @Override
    protected void onDisable() {
        if (ipc != null) ipc.stop();
        ipc = null;
    }

    @Override
    protected void tick() {
        if (ipc == null) return;
        ipc.update(activity());
        DiscordIpc.Status now = ipc.status();
        if (now == reported || now == DiscordIpc.Status.CONNECTING) return;
        reported = now;
        if (now == DiscordIpc.Status.CONNECTED) print("[discord] status active");
        else if (now == DiscordIpc.Status.NOT_RUNNING) print("[discord] Discord not found (" + ipc.detail() + "), retrying every 15 s");
        else if (now == DiscordIpc.Status.REJECTED) print("[discord] refused by Discord: " + ipc.detail());
    }

    /** What Discord shows right now. Texts in English: the player's friends read them. */
    Map<String, Object> activity() {
        int on = 0;
        for (Module m : manager().all()) {
            if (m.isEnabled() && m != this && !(m instanceof ModuleList) && m.category() != Category.COSMETICS) on++;
        }
        String state = host().inWorld() && on > 0 ? place() + " - " + on + (on == 1 ? " module on" : " modules on") : place();
        Map<String, Object> a = DiscordIpc.activity("Minecraft " + host().mcVersion(), state, startSeconds, IMAGE, "Skidded Client");
        Map<String, Object> button = new LinkedHashMap<String, Object>();
        button.put("label", "Download Skidded Client");
        button.put("url", DOWNLOAD_URL);
        a.put("buttons", Collections.singletonList(button));
        return a;
    }

    private String place() {
        if (!host().inWorld()) return "In the menus";
        PlayerView p = host().player();
        if (p == null || p.dimension == null) return "In game";
        switch (p.dimension) {
            case OVERWORLD:
                return "In the Overworld";
            case NETHER:
                return "In the Nether";
            case END:
                return "In the End";
            default:
                return "In game";
        }
    }
}
