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
 * Registry of settings and their file: one "key=value" line per setting, sorted by key, in UTF-8, with "\\", "\n" and
 * "\r" escaped in the value. A key in the file that no setting declares (a module from another version, not yet
 * registered) is kept and rewritten as is; it is applied when the setting registers. An unreadable value
 * keeps the default value and is reported by load(), which throws nothing for a missing file.
 */
public final class Config {
    private final Map<String, Setting<?>> settings = new LinkedHashMap<String, Setting<?>>();
    private final Map<String, String> unclaimed = new TreeMap<String, String>();

    public synchronized <T> Setting<T> register(Setting<T> setting) {
        if (settings.containsKey(setting.key())) throw new IllegalArgumentException("key already registered: " + setting.key());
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

    /** Reads the file; returns the problems met (unreadable line, invalid value), empty if everything is readable. */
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
                problems.add("line " + (i + 1) + " unreadable: " + line);
                continue;
            }
            String text = unescape(line.substring(eq + 1));
            Setting<?> setting = settings.get(key);
            if (setting == null) unclaimed.put(key, text);
            else if (!setting.deserialize(text)) problems.add("line " + (i + 1) + ": invalid value for " + key + ": " + text);
        }
        return problems;
    }

    /** Writes the file in one go: a neighboring temporary file then a move, never a half-written file. */
    public synchronized void save(Path file) throws IOException {
        Map<String, String> sorted = new TreeMap<String, String>(unclaimed);
        for (Setting<?> setting : settings.values()) sorted.put(setting.key(), setting.serialize());
        StringBuilder out = new StringBuilder("# skidded : reglages\n");
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            out.append(entry.getKey()).append('=').append(escape(entry.getValue())).append('\n');
        }
        writeAtomic(file, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Creates the folder if needed then replaces the file in one go (neighboring temporary then move). */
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
