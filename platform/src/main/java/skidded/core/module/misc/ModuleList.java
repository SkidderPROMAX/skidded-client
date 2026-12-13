package skidded.core.module.misc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.Supported;
import skidded.core.render.Renderer2D;

/**
 * The enabled modules listed in a screen corner, longest name first, each line with an accent bar: what the player has running at a
 * glance. A "Skidded" watermark sits above the list in the left corner. Itself and the cosmetics are never listed.
 */
@Supported(from = "1.8.9")
public final class ModuleList extends Module {
    /** Accent of the client (the launcher's violet). */
    public static final int ACCENT = 0xFF7C5CFF;

    public enum Side {
        RIGHT, LEFT
    }

    private Setting<Side> side;
    private Setting<Boolean> background;
    private Setting<Boolean> watermark;

    public ModuleList() {
        super(Category.MISC, "Lists the enabled modules in a screen corner", Capability.HUD);
    }

    @Override
    protected void init() {
        side = setting(Setting.choice("modulelist.side", Side.RIGHT));
        background = setting(Setting.bool("modulelist.background", true));
        watermark = setting(Setting.bool("modulelist.watermark", true));
    }

    /** The names to list, longest first (ties by name, so the order never flickers). */
    public static List<String> lines(List<Module> modules, final Renderer2D r) {
        List<String> names = new ArrayList<String>();
        for (Module m : modules) {
            if (m.isEnabled() && !(m instanceof ModuleList) && m.category() != Category.COSMETICS) names.add(m.name());
        }
        Collections.sort(names, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int w = r.textWidth(b) - r.textWidth(a);
                return w != 0 ? w : a.compareTo(b);
            }
        });
        return names;
    }

    @Override
    protected void render2D(Renderer2D r) {
        boolean right = side.get() == Side.RIGHT;
        int h = r.fontHeight() + 2;
        int y = 2;
        if (watermark.get().booleanValue()) {   // in the other top corner, so it never overlaps the list
            int wx = right ? 2 : r.guiWidth() - r.textWidth("Skidded") - 6;
            r.drawText("S", wx + 2, 2, ACCENT, true);
            r.drawText("kidded", wx + 2 + r.textWidth("S"), 2, 0xFFFFFFFF, true);
        }
        for (String name : lines(manager().all(), r)) {
            int w = r.textWidth(name) + 6;
            int x = right ? r.guiWidth() - w - 2 : 2;
            if (background.get().booleanValue()) r.fillRect(x, y, w, h, 0x90000000);
            r.fillRect(right ? x + w : x - 2, y, 2, h, ACCENT);
            r.drawText(name, x + 3, y + 2, 0xFFFFFFFF, true);
            y += h;
        }
    }
}
