package skidded.core.module.cosmetics;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import skidded.core.config.Config;
import skidded.core.cosmetics.CosmeticsConfig;
import skidded.core.cosmetics.Issue;
import skidded.core.cosmetics.Param;
import skidded.core.cosmetics.Schema;
import skidded.core.json.Json;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.CommandHandler;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * The cosmetics module: player model, emotes, cosmetics, auras, orbiters, impact and walk effects, skybox, as pure client-side
 * rendering (no packet, no effect on the game). Lot 0: the foundation only. It reads {@code config/skidded/cosmetics/config.json} (written
 * with its defaults on first launch, documented by config.schema.json next to it), is toggled by the toggle_key key even
 * when it is disabled, rereads the file when it changes (hot_reload) and keeps the old config if the new one has an error, applies
 * named presets (.cosmetics preset name). Rendering arrives with the following lots, through the RenderBridge and ModelBridge bridges.
 *
 * <p>shortcut: change detection compares the file's date and size every reload_poll_ticks ticks (20 = one second);
 * a same-size write within the same millisecond goes unnoticed, ".cosmetics reload" rereads it.
 */
@Supported(from = "1.8.9")
public final class Cosmetics extends Module {
    private static final String TAG = "[cosmetics] ";
    private static final int PENDING_MAX = 16;
    private static final int SHOWN_ISSUES = 4;
    private static final long MAX_BYTES = 1L << 20;   // a config.json over 1 MB is not a config

    private final Param toggleKey = Schema.v1().find("toggle_key");
    private final Param hotReload = Schema.v1().find("hot_reload");
    private final Param pollTicks = Schema.v1().find("reload_poll_ticks");
    private final List<String> pending = new ArrayList<String>();
    private CosmeticsConfig config;
    private Path file;
    private File watched;
    private long lastModified;
    private long lastLength;
    private int sinceCheck;

    public Cosmetics() {
        super(Category.COSMETICS, "Modele, emotes, cosmetiques, auras, effets et skybox (rendu cote client) ; .cosmetics pour les presets", Capability.PRINT,
                Capability.KEYBOARD);
    }

    @Override
    protected void init() {
        config = CosmeticsConfig.defaults();
        Path dir = dataDir();
        if (dir != null) {
            file = dir.resolve("cosmetics").resolve("config.json");
            watched = file.toFile();
            load("demarrage");
        }
        bindKey(config.active().text(toggleKey));
        command("cosmetics", "[reload | preset <nom>]", new CommandHandler() {
            @Override
            public void run(String[] args) {
                handle(args);
            }
        });
    }

    @Override
    protected void onEnable() {
        if (!host().inWorld()) return;
        for (String line : pending) print(line);
        pending.clear();
        print(TAG + "preset " + config.activeName() + ", touche " + config.active().text(toggleKey) + " pour basculer");
    }

    @Override
    protected void tick() {
        if (file == null || !config.active().flag(hotReload)) return;
        if (++sinceCheck < config.active().integer(pollTicks)) return;
        sinceCheck = 0;
        if (watched.lastModified() != lastModified || watched.length() != lastLength) load("fichier modifie");
    }

    // --- commands

    private void handle(String[] args) {
        if (args.length == 0) {
            say("preset " + config.activeName() + " (disponibles : " + config.presetNames() + ")");
            say("touche " + config.active().text(toggleKey) + ", fichier " + (file == null ? "(en memoire)" : file));
        } else if (args[0].equalsIgnoreCase("reload") && args.length == 1) {
            if (file == null) say("aucun fichier : config en memoire");
            else load("commande");
        } else if (args[0].equalsIgnoreCase("preset") && args.length <= 2) {
            if (args.length == 1) say("presets : " + config.presetNames() + " (actif : " + config.activeName() + ")");
            else selectPreset(args[1]);
        } else {
            say("usage : .cosmetics [reload | preset <nom>]");
        }
    }

    private void selectPreset(String name) {
        if (!config.select(name)) {
            say("preset inconnu : " + name + " (disponibles : " + config.presetNames() + ")");
            return;
        }
        say("preset " + name);
        if (file == null) return;
        try {   // the choice survives a restart: active_preset is rewritten in the file
            Map<String, Object> root = Json.obj(Json.parse(read()));
            root.put("active_preset", name);
            Config.writeAtomic(file, (Json.write(root, true) + "\n").getBytes(StandardCharsets.UTF_8));
            remember();
        } catch (IOException | RuntimeException e) {
            say("preset applique, mais fichier non reecrit : " + e);
        }
    }

    // --- file

    /** Reads config.json (creates it with its defaults if missing); a rejected config leaves the previous one in place. */
    private void load(String why) {
        sinceCheck = 0;
        try {   // the schema is documentation only: failing to write it must not block loading the config
            writeIfDifferent(file.resolveSibling("config.schema.json"), Schema.v1().describe());
        } catch (IOException e) {
            say("config.schema.json non ecrit : " + e);
        }
        String text;
        try {
            if (!Files.exists(file)) Config.writeAtomic(file, CosmeticsConfig.defaultJson().getBytes(StandardCharsets.UTF_8));
            text = read();
        } catch (IOException e) {
            remember();   // an unreadable file is retried only once it changes, like a rejected one
            say("config illisible : " + e);
            return;
        }
        remember();   // even if rejected, this content is reread only if it changes: the error does not repeat on every check
        CosmeticsConfig.Result result = CosmeticsConfig.parse(text);
        report(result.issues);
        if (result.config == null) {
            say("config refusee (" + why + ") : la precedente reste active");
            return;
        }
        config = result.config;
        bindKey(config.active().text(toggleKey));
        say("config chargee (" + why + ") : preset " + config.activeName());
    }

    private String read() throws IOException {
        if (Files.size(file) > MAX_BYTES) throw new IOException("fichier de plus de 1 Mo");
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static void writeIfDifferent(Path path, String content) throws IOException {
        byte[] data = content.getBytes(StandardCharsets.UTF_8);
        if (!Files.exists(path) || !Arrays.equals(Files.readAllBytes(path), data)) Config.writeAtomic(path, data);
    }

    private void remember() {
        lastModified = watched.lastModified();
        lastLength = watched.length();
    }

    private void report(List<Issue> issues) {
        int shown = 0;
        for (int pass = 0; pass < 2; pass++) {   // errors first, then warnings
            for (Issue i : issues) {
                if (i.error != (pass == 0)) continue;
                System.err.println("[skidded] cosmetics " + file + " : " + i);
                if (shown++ < SHOWN_ISSUES) say(i.toString());
            }
        }
        if (shown > SHOWN_ISSUES) say("(" + (shown - SHOWN_ISSUES) + " autres dans le journal du jeu)");
    }

    /** One line for the player: right away if they are in a game and the module is active, otherwise on activation. */
    private void say(String message) {
        String line = TAG + message;
        if (isEnabled() && host().inWorld()) {
            print(line);
        } else if (pending.size() < PENDING_MAX) {
            pending.add(line);
        }
    }
}
