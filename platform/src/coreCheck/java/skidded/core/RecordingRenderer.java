package skidded.core;

import java.util.ArrayList;
import java.util.List;
import skidded.core.render.Renderer2D;

/** Un dessinateur de test : garde les textes et les rectangles demandes par les modules. */
final class RecordingRenderer implements Renderer2D {
    final List<String> texts = new ArrayList<String>();
    int rects;

    boolean drew(String part) {
        for (String t : texts) {
            if (t.contains(part)) return true;
        }
        return false;
    }

    @Override
    public void fillRect(int x, int y, int width, int height, int argb) {
        rects++;
    }

    @Override
    public void drawText(String text, int x, int y, int argb, boolean shadow) {
        texts.add(text);
    }

    @Override
    public int textWidth(String text) {
        return text.length() * 6;
    }

    @Override
    public int fontHeight() {
        return 9;
    }

    @Override
    public int guiWidth() {
        return 427;
    }

    @Override
    public int guiHeight() {
        return 240;
    }

    @Override
    public int guiScale() {
        return 2;
    }
}
