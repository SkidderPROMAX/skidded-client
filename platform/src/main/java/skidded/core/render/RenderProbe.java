package skidded.core.render;

/**
 * Render probe: draws a magenta rectangle and white text on a black background, then checks on the pixels actually displayed
 * that the rectangle is exact and that the text is crisp (white or black, nothing in between). The text is summarized by a pixel
 * count and a fingerprint: two versions that display "identically" give the same line. The core can neither draw nor
 * read the screen: it receives a {@link Renderer2D} and a {@link PixelGrid}.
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

    /** What was drawn, in GUI pixels, to know where to look on screen. */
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

        /** The line the smoke compares from one version to the next. */
        public String line() {
            return "render rect=" + (rectOk ? "ok" : "KO") + " text-pixels=" + textPixels + " text-other=" + otherPixels
                    + " text-hash=" + Long.toHexString(textHash) + " " + (ok ? "ok" : "KO");
        }
    }

    public static Plan draw(Renderer2D r) {
        int scale = r.guiScale();
        if (scale < 1) throw new IllegalArgumentException("invalid GUI scale: " + scale);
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
        long hash = 0xcbf29ce484222325L;   // FNV-1a 64-bit over the text mask, row by row, size included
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
