package skidded.core.text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Texte stylé immuable : une suite de morceaux, chacun avec son style complet (pas d'héritage entre morceaux). Les hôtes de
 * version le convertissent vers leur type de texte natif ; {@link #toLegacy()} donne la forme à codes « § » du chat de 1.8.9.
 */
public final class Text {
    /** Un morceau de texte avec son style. */
    public static final class Span {
        public final String text;
        public final Style style;

        Span(String text, Style style) {
            this.text = text;
            this.style = style;
        }
    }

    private static final Text EMPTY = new Text(Collections.<Span>emptyList());
    private static final char SECTION = '\u00A7';

    private final List<Span> spans;

    private Text(List<Span> spans) {
        this.spans = spans;
    }

    public static Text empty() {
        return EMPTY;
    }

    public static Text literal(String text) {
        return text.isEmpty() ? EMPTY : new Text(Collections.singletonList(new Span(text, Style.NONE)));
    }

    public static Text colored(String text, int rgb) {
        return literal(text).withStyle(Style.NONE.withColor(rgb));
    }

    /**
     * Lit une chaîne à codes « § ». Une couleur remet les attributs à zéro, k l m n o les ajoutent, r remet tout à zéro, comme
     * dans Minecraft. Un code inconnu est ignoré avec son caractère.
     */
    public static Text parseLegacy(String legacy) {
        List<Span> out = new ArrayList<Span>();
        Style style = Style.NONE;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            if (c != SECTION || i + 1 >= legacy.length()) {
                run.append(c);
                continue;
            }
            if (run.length() > 0) {
                out.add(new Span(run.toString(), style));
                run.setLength(0);
            }
            char code = Character.toLowerCase(legacy.charAt(++i));
            LegacyColor color = LegacyColor.byCode(code);
            if (color != null) style = Style.NONE.withColor(color.rgb);
            else if (code == 'k') style = style.withObfuscated(true);
            else if (code == 'l') style = style.withBold(true);
            else if (code == 'm') style = style.withStrikethrough(true);
            else if (code == 'n') style = style.withUnderline(true);
            else if (code == 'o') style = style.withItalic(true);
            else if (code == 'r') style = Style.NONE;
        }
        if (run.length() > 0) out.add(new Span(run.toString(), style));
        return out.isEmpty() ? EMPTY : new Text(Collections.unmodifiableList(out));
    }

    /** Retire les codes « § » : le texte tel qu'un joueur le lit. */
    public static String stripLegacy(String legacy) {
        return parseLegacy(legacy).plain();
    }

    public List<Span> spans() {
        return spans;
    }

    public Text append(Text other) {
        if (other.spans.isEmpty()) return this;
        if (spans.isEmpty()) return other;
        List<Span> joined = new ArrayList<Span>(spans.size() + other.spans.size());
        joined.addAll(spans);
        joined.addAll(other.spans);
        return new Text(Collections.unmodifiableList(joined));
    }

    public Text append(String plainText) {
        return append(literal(plainText));
    }

    /** Remplace le style de tous les morceaux. */
    public Text withStyle(Style style) {
        List<Span> restyled = new ArrayList<Span>(spans.size());
        for (Span span : spans) restyled.add(new Span(span.text, style));
        return new Text(Collections.unmodifiableList(restyled));
    }

    public String plain() {
        StringBuilder sb = new StringBuilder();
        for (Span span : spans) sb.append(span.text);
        return sb.toString();
    }

    /** Forme à codes « § ». Une couleur hors des 16 d'origine devient la plus proche. Chaque morceau stylé repart de « §r ». */
    public String toLegacy() {
        StringBuilder sb = new StringBuilder();
        boolean styled = false;
        for (Span span : spans) {
            Style s = span.style;
            boolean needsStyle = !s.equals(Style.NONE);
            if (styled) sb.append(SECTION).append('r');
            if (s.hasColor()) sb.append(SECTION).append(LegacyColor.nearest(s.rgb).code);
            if (s.bold) sb.append(SECTION).append('l');
            if (s.italic) sb.append(SECTION).append('o');
            if (s.underline) sb.append(SECTION).append('n');
            if (s.strikethrough) sb.append(SECTION).append('m');
            if (s.obfuscated) sb.append(SECTION).append('k');
            sb.append(span.text);
            styled = needsStyle;
        }
        return sb.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Text)) return false;
        List<Span> other = ((Text) o).spans;
        if (other.size() != spans.size()) return false;
        for (int i = 0; i < spans.size(); i++) {
            if (!spans.get(i).text.equals(other.get(i).text) || !spans.get(i).style.equals(other.get(i).style)) return false;
        }
        return true;
    }

    @Override
    public int hashCode() {
        int h = 1;
        for (Span span : spans) h = 31 * h + span.text.hashCode() * 17 + span.style.hashCode();
        return h;
    }

    @Override
    public String toString() {
        return plain();
    }
}
