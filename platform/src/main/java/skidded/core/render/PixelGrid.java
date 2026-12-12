package skidded.core.render;

/** Pixels read from the screen, origin at the top left. Used to check what a render engine actually drew. */
public interface PixelGrid {
    int width();

    int height();

    /** Color of pixel (x, y); only the 24 RGB bits count. */
    int rgb(int x, int y);
}
