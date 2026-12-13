package skidded.core.module.cosmetics;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import skidded.core.config.Config;
import skidded.core.cosmetics.Anim;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.core.cosmetics.CosmeticsConfig;
import skidded.core.cosmetics.GeoMesh;
import skidded.core.cosmetics.Geometry;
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
 * rendering (no packet, no effect on the game). Lot 1: the avatar (model/, the player's own skin on the rig) and the emotes (anims/,
 * .emote) are drawn by each version's player renderer through {@link #avatar(AvatarState)}. It reads {@code config/skidded/cosmetics/config.json} (written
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
    private final Param avatarOn = Schema.v1().find("avatar/enabled");
    private final Param avatarModel = Schema.v1().find("avatar/model");
    private final Param emotesOn = Schema.v1().find("emotes/enabled");
    private final Param blendIn = Schema.v1().find("emotes/blend_in");
    private final Param blendOut = Schema.v1().find("emotes/blend_out");
    private final Param easing = Schema.v1().find("emotes/easing");
    private final Map<String, Anim> emotes = new LinkedHashMap<String, Anim>();
    /** [0] classic skin, [1] slim arms (model variant <name>_slim); null when the file is missing or invalid. */
    private final Avatar[] avatars = new Avatar[2];
    private String avatarName;
    private long lastFrame;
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
        loadAvatar();
        command("emote", "<nom> | stop | list", new CommandHandler() {
            @Override
            public void run(String[] args) {
                emote(args);
            }
        });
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

    // --- avatar and emotes

    /**
     * The avatar posed for this frame, or null when the vanilla model must be drawn (module off, avatar/enabled false, model missing).
     * Called by each version's player renderer, render thread only.
     */
    public Avatar avatar(AvatarState state) {
        Avatar avatar = avatars[state.slim && avatars[1] != null ? 1 : 0];
        if (!isEnabled() || avatar == null || !config.active().flag(avatarOn)) return null;
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min((now - lastFrame) / 1e9f, 0.25f);
        lastFrame = now;
        avatar.blend((float) config.active().num(blendIn), (float) config.active().num(blendOut), config.active().text(easing));
        avatar.update(state, dt);
        return avatar;
    }

    private void loadAvatar() {
        String name = config.active().text(avatarModel);
        if (name.equals(avatarName) && avatars[0] != null) return;
        avatarName = name;
        avatars[0] = avatars[1] = null;
        emotes.clear();
        try {
            for (int v = 0; v < 2; v++) {
                String file = "model/" + name + (v == 1 ? "_slim" : "") + ".geo.json";
                String text = resource(file);
                if (text == null) {
                    if (v == 0) say("modele introuvable : " + file);
                    continue;   // no slim variant: the classic model serves both skins
                }
                Geometry.Result geo = Geometry.parse(text);
                report(geo.issues);
                if (geo.geometry != null) avatars[v] = new Avatar(GeoMesh.build(geo.geometry, 0));
            }
            if (avatars[0] == null) return;
            for (String e : Anim.builtIn()) {
                String a = resource("anims/" + e + ".anim.json");
                List<Issue> issues = new ArrayList<Issue>();
                Anim anim = a == null ? null : Anim.parse(a, avatars[0].mesh.boneNames, issues);
                report(issues);
                if (anim != null) emotes.put(anim.name, anim);
            }
        } catch (IOException e) {
            say("modele illisible : " + e);
        }
    }

    private void emote(String[] args) {
        if (avatars[0] == null) {
            say("pas d'avatar charge");
        } else if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            say("emotes : " + emotes.keySet() + " (.emote <nom>, .emote stop)");
        } else if (args[0].equalsIgnoreCase("stop")) {
            for (Avatar a : avatars) {
                if (a != null) a.stop();
            }
        } else if (!config.active().flag(emotesOn)) {
            say("emotes desactivees (emotes/enabled)");
        } else {
            Anim a = emotes.get(args[0].toLowerCase(java.util.Locale.ROOT));
            if (a == null) say("emote inconnue : " + args[0] + " (" + emotes.keySet() + ")");
            else {
                for (Avatar av : avatars) {
                    if (av != null) av.play(a);   // both variants: a skin change mid-emote keeps the emote
                }
            }
        }
    }

    /** A text resource of the jar under skidded/cosmetics/, null if absent. */
    private static String resource(String path) throws IOException {
        InputStream in = Cosmetics.class.getResourceAsStream("/skidded/cosmetics/" + path);
        if (in == null) return null;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int r; (r = in.read(buf)) > 0; ) {
                if (out.size() + r > MAX_BYTES) throw new IOException(path + " : plus de 1 Mo");
                out.write(buf, 0, r);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            in.close();
        }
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
        loadAvatar();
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
