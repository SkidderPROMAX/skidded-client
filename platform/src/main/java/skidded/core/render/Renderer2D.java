package skidded.core.render;

/**
 * 2D drawing in GUI pixels (the game interface's unit: one GUI pixel is {@link #guiScale()} screen pixels), as the
 * modules see it. One implementation per render engine: fixed function under 1.8.9, matrix stack (PoseStack) from 1.16 to
 * 1.19, GuiGraphics from 1.20. No module draws without going through this interface.
 */
public interface Renderer2D {
    /** Filled rectangle with top-left corner (x, y); argb is 0xAARRGGBB. */
    void fillRect(int x, int y, int width, int height, int argb);

    /** Text, the game's default font, top-left corner at (x, y), with or without shadow. */
    void drawText(String text, int x, int y, int argb, boolean shadow);

    /** Width of the text in GUI pixels. */
    int textWidth(String text);

    /** Height of the font in GUI pixels. */
    int fontHeight();

    int guiWidth();

    int guiHeight();

    /** Screen pixels per GUI pixel. */
    int guiScale();
}
