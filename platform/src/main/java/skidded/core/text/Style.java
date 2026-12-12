package skidded.core.text;

/** Style d'un morceau de texte : couleur RVB (-1 : aucune) et cinq attributs. Immuable. */
public final class Style {
    public static final Style NONE = new Style(-1, false, false, false, false, false);

    public final int rgb;
    public final boolean bold;
    public final boolean italic;
    public final boolean underline;
    public final boolean strikethrough;
    public final boolean obfuscated;

    private Style(int rgb, boolean bold, boolean italic, boolean underline, boolean strikethrough, boolean obfuscated) {
        this.rgb = rgb;
        this.bold = bold;
        this.italic = italic;
        this.underline = underline;
        this.strikethrough = strikethrough;
        this.obfuscated = obfuscated;
    }

    public boolean hasColor() {
        return rgb >= 0;
    }

    public Style withColor(int newRgb) {
        return new Style(newRgb & 0xFFFFFF, bold, italic, underline, strikethrough, obfuscated);
    }

    public Style withBold(boolean on) {
        return new Style(rgb, on, italic, underline, strikethrough, obfuscated);
    }

    public Style withItalic(boolean on) {
        return new Style(rgb, bold, on, underline, strikethrough, obfuscated);
    }

    public Style withUnderline(boolean on) {
        return new Style(rgb, bold, italic, on, strikethrough, obfuscated);
    }

    public Style withStrikethrough(boolean on) {
        return new Style(rgb, bold, italic, underline, on, obfuscated);
    }

    public Style withObfuscated(boolean on) {
        return new Style(rgb, bold, italic, underline, strikethrough, on);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Style)) return false;
        Style s = (Style) o;
        return rgb == s.rgb && bold == s.bold && italic == s.italic && underline == s.underline
                && strikethrough == s.strikethrough && obfuscated == s.obfuscated;
    }

    @Override
    public int hashCode() {
        int h = rgb;
        h = 31 * h + (bold ? 1 : 0);
        h = 31 * h + (italic ? 1 : 0);
        h = 31 * h + (underline ? 1 : 0);
        h = 31 * h + (strikethrough ? 1 : 0);
        h = 31 * h + (obfuscated ? 1 : 0);
        return h;
    }
}
