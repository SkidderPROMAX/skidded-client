package skidded.core.text;

/** The 16 colors of the section-sign (U+00A7) codes: the only colors 1.8.9 chat knows. */
public enum LegacyColor {
    BLACK('0', 0x000000),
    DARK_BLUE('1', 0x0000AA),
    DARK_GREEN('2', 0x00AA00),
    DARK_AQUA('3', 0x00AAAA),
    DARK_RED('4', 0xAA0000),
    DARK_PURPLE('5', 0xAA00AA),
    GOLD('6', 0xFFAA00),
    GRAY('7', 0xAAAAAA),
    DARK_GRAY('8', 0x555555),
    BLUE('9', 0x5555FF),
    GREEN('a', 0x55FF55),
    AQUA('b', 0x55FFFF),
    RED('c', 0xFF5555),
    LIGHT_PURPLE('d', 0xFF55FF),
    YELLOW('e', 0xFFFF55),
    WHITE('f', 0xFFFFFF);

    public final char code;
    public final int rgb;

    LegacyColor(char code, int rgb) {
        this.code = code;
        this.rgb = rgb;
    }

    /** The color of the given code (0-9, a-f, uppercase accepted), or null. */
    public static LegacyColor byCode(char code) {
        char c = Character.toLowerCase(code);
        for (LegacyColor color : values()) {
            if (color.code == c) return color;
        }
        return null;
    }

    /** The color closest to any RGB, in the sense of Euclidean distance. */
    public static LegacyColor nearest(int rgb) {
        LegacyColor best = WHITE;
        long bestDistance = Long.MAX_VALUE;
        for (LegacyColor color : values()) {
            long dr = ((rgb >> 16) & 0xFF) - ((color.rgb >> 16) & 0xFF);
            long dg = ((rgb >> 8) & 0xFF) - ((color.rgb >> 8) & 0xFF);
            long db = (rgb & 0xFF) - (color.rgb & 0xFF);
            long distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = color;
            }
        }
        return best;
    }
}
