package skidded.core.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Registre des réglages et leur fichier : une ligne « cle=valeur » par réglage, triée par clé, en UTF-8, avec « \\ », « \n » et
 * « \r » échappés dans la valeur. Une clé du fichier qu'aucun réglage ne déclare (un module d'une autre version, pas encore
 * enregistré) est gardée et réécrite telle quelle ; elle est appliquée quand le réglage s'enregistre. Une valeur illisible
 * garde la valeur par défaut et est signalée par load(), qui ne lève rien pour un fichier absent.
 */
public final class Config {
    private final Map<String, Setting<?>> settings = new LinkedHashMap<String, Setting<?>>();
    private final Map<String, String> unclaimed = new TreeMap<String, String>();

    public synchronized <T> Setting<T> register(Setting<T> setting) {
        if (settings.containsKey(setting.key())) throw new IllegalArgumentException("cle deja enregistree : " + setting.key());
        settings.put(setting.key(), setting);
        String pending = unclaimed.remove(setting.key());
        if (pending != null) setting.deserialize(pending);
        return setting;
    }

    public synchronized Setting<?> find(String key) {
        return settings.get(key);
    }

    public synchronized List<Setting<?>> all() {
        return Collections.unmodifiableList(new ArrayList<Setting<?>>(settings.values()));
    }

    /** Lit le fichier ; renvoie les problèmes rencontrés (ligne illisible, valeur invalide), vide si tout est lisible. */
    public synchronized List<String> load(Path file) throws IOException {
        List<String> problems = new ArrayList<String>();
        if (!Files.exists(file)) return problems;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            int eq = line.indexOf('=');
            String key = eq > 0 ? line.substring(0, eq).trim() : "";
            if (!Setting.validKey(key)) {
                problems.add("ligne " + (i + 1) + " illisible : " + line);
                continue;
            }
            String text = unescape(line.substring(eq + 1));
            Setting<?> setting = settings.get(key);
            if (setting == null) unclaimed.put(key, text);
            else if (!setting.deserialize(text)) problems.add("ligne " + (i + 1) + " : valeur invalide pour " + key + " : " + text);
        }
        return problems;
    }

    /** Écrit le fichier d'un coup : un fichier temporaire voisin puis un déplacement, jamais un fichier à moitié écrit. */
    public synchronized void save(Path file) throws IOException {
        Map<String, String> sorted = new TreeMap<String, String>(unclaimed);
        for (Setting<?> setting : settings.values()) sorted.put(setting.key(), setting.serialize());
        StringBuilder out = new StringBuilder("# skidded : reglages\n");
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            out.append(entry.getKey()).append('=').append(escape(entry.getValue())).append('\n');
        }
        writeAtomic(file, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Crée le dossier au besoin puis remplace le fichier d'un coup (voisin temporaire puis déplacement). */
    public static void writeAtomic(Path file, byte[] data) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temp, data);
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') sb.append("\\\\");
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String unescape(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\\' || i + 1 >= text.length()) {
                sb.append(c);
                continue;
            }
            char next = text.charAt(++i);
            if (next == 'n') sb.append('\n');
            else if (next == 'r') sb.append('\r');
            else sb.append(next);
        }
        return sb.toString();
    }
}
