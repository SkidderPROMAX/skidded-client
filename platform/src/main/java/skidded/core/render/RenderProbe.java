package skidded.core.render;

/**
 * Sonde de rendu : dessine un rectangle magenta et un texte blanc sur fond noir, puis vérifie sur les pixels réellement affichés
 * que le rectangle est exact et que le texte est net (blanc ou noir, rien entre les deux). Le texte est résumé par un nombre de
 * pixels et une empreinte : deux versions qui affichent « identiquement » donnent la même ligne. Le coeur ne sait ni dessiner ni
 * lire l'écran : il reçoit un {@link Renderer2D} et une {@link PixelGrid}.
 */
public final class RenderProbe {
    public static final int RECT_RGB = 0xFF00FF;
    public static final int BACKGROUND_RGB = 0x000000;
    public static final int TEXT_RGB = 0xFFFFFF;
    public static final String TEXT = "Skidded 0123";

    private static final int RECT_X = 4;
    private static final int RECT_Y = 4;
    private static final int RECT_W = 24;
    private static final int RECT_H = 16;
    private static final int BOX_X = 4;
    private static final int BOX_Y = 24;
    private static final int PAD = 2;

    private RenderProbe() {
    }

    /** Ce qui a été dessiné, en pixels GUI, pour savoir où regarder à l'écran. */
    public static final class Plan {
        public final int scale;
        public final int boxWidth;
        public final int boxHeight;

        Plan(int scale, int boxWidth, int boxHeight) {
            this.scale = scale;
            this.boxWidth = boxWidth;
            this.boxHeight = boxHeight;
        }
    }

    public static final class Result {
        public final boolean ok;
        public final boolean rectOk;
        public final int textPixels;
        public final int otherPixels;
        public final long textHash;

        Result(boolean ok, boolean rectOk, int textPixels, int otherPixels, long textHash) {
            this.ok = ok;
            this.rectOk = rectOk;
            this.textPixels = textPixels;
            this.otherPixels = otherPixels;
            this.textHash = textHash;
        }

        /** La ligne que le smoke compare d'une version à l'autre. */
        public String line() {
            return "render rect=" + (rectOk ? "ok" : "KO") + " text-pixels=" + textPixels + " text-other=" + otherPixels
                    + " text-hash=" + Long.toHexString(textHash) + " " + (ok ? "ok" : "KO");
        }
    }

    public static Plan draw(Renderer2D r) {
        int scale = r.guiScale();
        if (scale < 1) throw new IllegalArgumentException("echelle GUI invalide : " + scale);
        int boxWidth = r.textWidth(TEXT) + 2 * PAD;
        int boxHeight = r.fontHeight() + 2 * PAD;
        r.fillRect(RECT_X, RECT_Y, RECT_W, RECT_H, 0xFF000000 | RECT_RGB);
        r.fillRect(BOX_X, BOX_Y, boxWidth, boxHeight, 0xFF000000 | BACKGROUND_RGB);
        r.drawText(TEXT, BOX_X + PAD, BOX_Y + PAD, 0xFF000000 | TEXT_RGB, false);
        return new Plan(scale, boxWidth, boxHeight);
    }

    public static Result verify(Plan plan, PixelGrid grid) {
        int s = plan.scale;
        boolean fits = (BOX_X + plan.boxWidth) * s <= grid.width() && (BOX_Y + plan.boxHeight) * s <= grid.height()
                && (RECT_X + RECT_W) * s <= grid.width() && (RECT_Y + RECT_H) * s <= grid.height();
        if (!fits) return new Result(false, false, 0, 0, 0);

        boolean rectOk = true;
        for (int y = RECT_Y * s; y < (RECT_Y + RECT_H) * s; y++) {
            for (int x = RECT_X * s; x < (RECT_X + RECT_W) * s; x++) {
                if ((grid.rgb(x, y) & 0xFFFFFF) != RECT_RGB) rectOk = false;
            }
        }

        int text = 0;
        int other = 0;
        long hash = 0xcbf29ce484222325L;   // FNV-1a 64 bits sur le masque du texte, ligne par ligne, taille comprise
        hash = (hash ^ plan.boxWidth) * 0x100000001b3L;
        hash = (hash ^ plan.boxHeight) * 0x100000001b3L;
        for (int y = BOX_Y * s; y < (BOX_Y + plan.boxHeight) * s; y++) {
            for (int x = BOX_X * s; x < (BOX_X + plan.boxWidth) * s; x++) {
                int rgb = grid.rgb(x, y) & 0xFFFFFF;
                boolean isText = rgb == TEXT_RGB;
                if (isText) text++;
                else if (rgb != BACKGROUND_RGB) other++;
                hash = (hash ^ (isText ? 1 : 0)) * 0x100000001b3L;
            }
        }
        boolean ok = rectOk && text > 0 && other == 0;
        return new Result(ok, rectOk, text, other, hash);
    }
}
