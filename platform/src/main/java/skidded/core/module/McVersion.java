package skidded.core.module;

/** Une version de Minecraft (« 1.16.5 »), comparée segment par segment : 1.8.9 &lt; 1.9 &lt; 1.16.1 &lt; 1.21.11. Versions de release seulement. */
public final class McVersion implements Comparable<McVersion> {
    private final String text;
    private final int[] parts;

    private McVersion(String text, int[] parts) {
        this.text = text;
        this.parts = parts;
    }

    public static McVersion parse(String text) {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("version vide");
        String[] segments = text.split("\\.", -1);
        int[] parts = new int[segments.length];
        for (int i = 0; i < segments.length; i++) {
            String s = segments[i];
            if (s.isEmpty() || s.length() > 4) throw new IllegalArgumentException("version invalide : " + text);
            for (int c = 0; c < s.length(); c++) {
                if (s.charAt(c) < '0' || s.charAt(c) > '9') throw new IllegalArgumentException("version invalide : " + text);
            }
            parts[i] = Integer.parseInt(s);
        }
        return new McVersion(text, parts);
    }

    @Override
    public int compareTo(McVersion o) {
        int n = Math.max(parts.length, o.parts.length);
        for (int i = 0; i < n; i++) {
            int a = i < parts.length ? parts[i] : 0;
            int b = i < o.parts.length ? o.parts[i] : 0;
            if (a != b) return a < b ? -1 : 1;
        }
        return 0;
    }

    public boolean isAtLeast(McVersion o) {
        return compareTo(o) >= 0;
    }

    public boolean isAtMost(McVersion o) {
        return compareTo(o) <= 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof McVersion && compareTo((McVersion) o) == 0;
    }

    @Override
    public int hashCode() {
        int end = parts.length;
        while (end > 0 && parts[end - 1] == 0) end--;
        int h = 1;
        for (int i = 0; i < end; i++) h = 31 * h + parts[i];
        return h;
    }

    @Override
    public String toString() {
        return text;
    }
}
