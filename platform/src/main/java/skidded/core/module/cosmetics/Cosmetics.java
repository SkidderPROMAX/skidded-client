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
 * Le module cosmétique : modèle de joueur, emotes, cosmétiques, auras, orbiteurs, effets d'impact et de marche, skybox, en rendu pur côté
 * client (aucun paquet, aucun effet sur le jeu). Lot 0 : le socle seulement. Il lit {@code config/skidded/cosmetics/config.json} (écrit
 * avec ses défauts au premier lancement, documenté par config.schema.json à côté), s'active et se désactive par la touche toggle_key même
 * quand il est désactivé, relit le fichier quand il change (hot_reload) et garde l'ancienne config si la nouvelle a une erreur, applique des
 * presets nommés (.cosmetics preset nom). Le rendu arrive avec les lots suivants, par les ponts RenderBridge et ModelBridge.
 *
 * <p>shortcut : la détection de modification compare la date et la taille du fichier toutes les reload_poll_ticks ticks (20 = une seconde) ;
 * une écriture de même taille dans la même milliseconde passe inaperçue, « .cosmetics reload » la relit.
 */
@Supported(from = "1.8.9")
public final class Cosmetics extends Module {
    private static final String TAG = "[cosmetics] ";
    private static final int PENDING_MAX = 16;
    private static final int SHOWN_ISSUES = 4;
    private static final long MAX_BYTES = 1L << 20;   // un config.json de plus de 1 Mo n'est pas une config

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

    // --- commandes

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
        try {   // le choix survit au redémarrage : active_preset est réécrit dans le fichier
            Map<String, Object> root = Json.obj(Json.parse(read()));
            root.put("active_preset", name);
            Config.writeAtomic(file, (Json.write(root, true) + "\n").getBytes(StandardCharsets.UTF_8));
            remember();
        } catch (IOException | RuntimeException e) {
            say("preset applique, mais fichier non reecrit : " + e);
        }
    }

    // --- fichier

    /** Lit config.json (le crée avec ses défauts s'il manque) ; une config refusée laisse l'ancienne en place. */
    private void load(String why) {
        sinceCheck = 0;
        String text;
        try {
            Path schemaFile = file.resolveSibling("config.schema.json");
            writeIfDifferent(schemaFile, Schema.v1().describe());
            if (!Files.exists(file)) Config.writeAtomic(file, CosmeticsConfig.defaultJson().getBytes(StandardCharsets.UTF_8));
            text = read();
        } catch (IOException e) {
            say("config illisible : " + e);
            return;
        }
        remember();   // même refusé, ce contenu-là n'est relu que s'il change : l'erreur ne se répète pas à chaque contrôle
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
        for (int pass = 0; pass < 2; pass++) {   // les erreurs d'abord, puis les avertissements
            for (Issue i : issues) {
                if (i.error != (pass == 0)) continue;
                System.err.println("[skidded] cosmetics " + file + " : " + i);
                if (shown++ < SHOWN_ISSUES) say(i.toString());
            }
        }
        if (shown > SHOWN_ISSUES) say("(" + (shown - SHOWN_ISSUES) + " autres dans le journal du jeu)");
    }

    /** Une ligne pour le joueur : tout de suite s'il est en partie et le module actif, sinon à l'activation. */
    private void say(String message) {
        String line = TAG + message;
        if (isEnabled() && host().inWorld()) {
            print(line);
        } else if (pending.size() < PENDING_MAX) {
            pending.add(line);
        }
    }
}
