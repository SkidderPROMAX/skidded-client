package skidded.core.gui;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import skidded.core.config.Setting;
import skidded.core.module.Category;
import skidded.core.module.Keys;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.misc.ModuleList;
import skidded.core.render.Renderer2D;

/**
 * The click GUI, the same on every version: a sidebar (categories shown or hidden, profiles), one column panel per category, a
 * search bar. A module row is white when the module is on; a left click toggles it, a right click (or the three dots) opens its
 * settings below it: switches, sliders, choices, texts, its key and the key mode (toggle or hold). Panels move by their header.
 *
 * <p>Immediate mode: each frame draws everything and records the clickable areas; a click is matched against the areas of the last
 * frame. Each version's screen only forwards the mouse, the keys and the frame with its {@link Renderer2D}. Coordinates are GUI pixels.
 *
 * <p>shortcut: panel positions live for the game session only (not saved), and a panel taller than the screen scrolls with the wheel
 * instead of being clipped by a scissor (rows outside are simply not drawn).
 */
public final class ClickGui {
    static final int SHADE = 0x88000000;
    static final int PANEL = 0xF2101015;
    static final int HEADER = 0xFF09090C;
    static final int HOVER = 0xFF1D1D26;
    static final int ACTIVE = 0xFFF0F0F4;
    static final int ACTIVE_HOVER = 0xFFFFFFFF;
    static final int SUB = 0xFF17171E;
    static final int TEXT = 0xFFE9E9F0;
    static final int DARK_TEXT = 0xFF0E0E12;
    static final int MUTED = 0xFF9090A0;
    static final int DIM = 0xFF4A4A56;
    static final int ACCENT = ModuleList.ACCENT;
    static final int W = 112;
    static final int ROW = 14;
    static final int SIDEBAR = 98;
    static final int TOP = 24;

    interface Action {
        void click(int button, int mx, int my);
    }

    /** A clickable area of the last frame (public for the core checks). */
    public static final class Hit {
        public final String id;
        public final int x, y, w, h;
        final Action action;

        Hit(String id, int x, int y, int w, int h, Action action) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
        }

        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    static final class Panel {
        final Category category;
        int x, y, scroll;
        boolean open = true;
        boolean visible;
        boolean placed;

        Panel(Category category) {
            this.category = category;
        }
    }

    private final ModuleManager manager;
    private final Runnable changed;
    private final Map<Category, Panel> panels = new EnumMap<Category, Panel>(Category.class);
    private final Set<Module> expanded = new HashSet<Module>();
    private List<Hit> hits = new ArrayList<Hit>();
    private List<Hit> building = new ArrayList<Hit>();
    private String search = "";
    private Module binding;
    private Setting<?> editing;
    private String buffer = "";
    private boolean profileFocus;
    private Setting<?> sliding;
    private int slideX, slideW;
    private Panel dragged;
    private int dragDx, dragDy;
    private String toast;
    private long toastUntil;
    private boolean laidOut;

    /** changed: called after every change the player makes (the platform saves the settings file). */
    public ClickGui(ModuleManager manager, Runnable changed) {
        this.manager = manager;
        this.changed = changed;
        for (Category c : Category.values()) panels.put(c, new Panel(c));
    }

    // --- input, forwarded by the version's screen

    public void mouseClicked(int mx, int my, int button) {
        boolean wasEditing = editing != null || profileFocus;
        for (int i = hits.size() - 1; i >= 0; i--) {   // the last drawn is on top
            Hit h = hits.get(i);
            if (h.contains(mx, my)) {
                if (!h.id.startsWith("text:") && wasEditing) commitText();
                h.action.click(button, mx, my);
                return;
            }
        }
        if (wasEditing) commitText();
        binding = null;
    }

    public void mouseReleased(int mx, int my, int button) {
        if (sliding != null) changed.run();
        sliding = null;
        dragged = null;
    }

    public void mouseScrolled(int mx, int my, double amount) {
        for (Panel p : panels.values()) {
            if (p.visible && mx >= p.x && mx < p.x + W && my >= p.y) p.scroll = Math.max(0, p.scroll - (int) Math.signum(amount) * ROW * 2);
        }
    }

    /**
     * A key by name: a {@link Keys} name, or ESCAPE, BACK, ENTER, DELETE. True if the GUI used it; false for ESCAPE when nothing is being
     * typed or bound: the screen then closes.
     */
    public boolean keyPressed(String key) {
        if (binding != null) {
            if (Keys.valid(key)) {
                manager.setUserBind(binding, key, manager.holdMode(binding));
                say(binding.name() + ": key " + key);
            } else if (key.equals("ESCAPE") || key.equals("BACK") || key.equals("DELETE")) {
                manager.setUserBind(binding, "", false);
                say(binding.name() + ": no key");
            } else {
                return true;   // a key that cannot be bound: still waiting
            }
            binding = null;
            changed.run();
            return true;
        }
        if (editing != null || profileFocus) {
            if (key.equals("ENTER")) commitText();
            else if (key.equals("ESCAPE")) cancelText();
            else if (key.equals("BACK") && !buffer.isEmpty()) buffer = buffer.substring(0, buffer.length() - 1);
            return true;
        }
        if (key.equals("BACK") && !search.isEmpty()) {
            search = search.substring(0, search.length() - 1);
            return true;
        }
        if (key.equals("ESCAPE") && !search.isEmpty()) {
            search = "";
            return true;
        }
        return false;
    }

    public void charTyped(char c) {
        if (c < 32 || c == 127 || binding != null) return;
        if (editing != null || profileFocus) {
            if (buffer.length() < 64) buffer += c;
        } else if (search.length() < 24 && (Character.isLetterOrDigit(c) || c == ' ')) {
            search += c;
            for (Panel p : panels.values()) p.scroll = 0;
        }
    }

    /** The screen closed: a text being typed is kept, a key being waited for is dropped. */
    public void closed() {
        if (editing != null || profileFocus) commitText();
        binding = null;
        sliding = null;
        dragged = null;
    }

    // --- frame

    public void render(Renderer2D r, int mx, int my) {
        building = new ArrayList<Hit>();
        if (!laidOut) layout(r);
        if (dragged != null) {
            dragged.x = clamp(mx - dragDx, 0, r.guiWidth() - W);
            dragged.y = clamp(my - dragDy, 0, r.guiHeight() - ROW);
        }
        if (sliding != null) slide(mx);
        r.fillRect(0, 0, r.guiWidth(), r.guiHeight(), SHADE);
        String hint = null;
        searchBar(r);
        hint = pick(hint, sidebar(r, mx, my));
        for (Panel p : panels.values()) {
            if (p.visible && p != dragged) hint = pick(hint, panel(r, p, mx, my));
        }
        if (dragged != null) hint = pick(hint, panel(r, dragged, mx, my));   // the panel being moved is drawn on top
        footer(r, hint);
        hits = building;
    }

    private static String pick(String a, String b) {
        return b != null ? b : a;
    }

    private void layout(Renderer2D r) {
        laidOut = true;
        int x = 6 + SIDEBAR + 8;
        for (Category c : new Category[] {Category.PVP, Category.MISC, Category.FARM, Category.SPEEDRUN, Category.COSMETICS}) {
            Panel p = panels.get(c);
            if (x + W <= r.guiWidth()) {
                p.x = x;
                p.y = TOP;
                p.visible = true;
                p.placed = true;
                x += W + 6;
            }
        }
    }

    private void searchBar(Renderer2D r) {
        int w = 170;
        int x = (r.guiWidth() - w) / 2;
        int y = 4;
        r.fillRect(x, y, w, ROW, PANEL);
        r.fillRect(x, y + ROW - 1, w, 1, search.isEmpty() ? DIM : ACCENT);
        boolean empty = search.isEmpty();
        text(r, empty ? "Type to search modules" : search + "_", x + 5, y + 3, empty ? DIM : TEXT);
        hit("search", x, y, w, ROW, (b, mx, my) -> {
            if (b == 1) search = "";
        });
    }

    private String sidebar(Renderer2D r, int mx, int my) {
        int x = 6;
        int y = TOP;
        String hint = null;
        r.fillRect(x, y, SIDEBAR, ROW + 4, HEADER);
        text(r, "S", x + 6, y + 5, ACCENT);
        text(r, "KIDDED", x + 6 + r.textWidth("S"), y + 5, TEXT);
        String v = manager.version().toString();
        text(r, v, x + SIDEBAR - 5 - r.textWidth(v), y + 5, DIM);
        r.fillRect(x, y + ROW + 4, SIDEBAR, 1, ACCENT);
        y += ROW + 5;
        int bodyTop = y;
        r.fillRect(x, y, SIDEBAR, 4, PANEL);
        y += 4;
        for (final Category c : Category.values()) {
            final Panel p = panels.get(c);
            boolean over = in(mx, my, x, y, SIDEBAR, ROW);
            r.fillRect(x, y, SIDEBAR, ROW, over ? HOVER : PANEL);
            if (p.visible) r.fillRect(x, y + 3, 2, ROW - 6, ACCENT);
            text(r, title(c), x + 8, y + 3, p.visible ? TEXT : MUTED);
            String n = enabledCount(c) + "";
            text(r, n, x + SIDEBAR - 6 - r.textWidth(n), y + 3, DIM);
            hit("category:" + c.name(), x, y, SIDEBAR, ROW, (b, ax, ay) -> {
                p.visible = !p.visible;
                if (p.visible && !p.placed) place(p);
                if (p.visible) p.scroll = 0;
            });
            if (over) hint = "Show or hide the " + title(c) + " panel";
            y += ROW;
        }
        r.fillRect(x, y, SIDEBAR, 6, PANEL);
        y += 6;
        r.fillRect(x, y, SIDEBAR, ROW, PANEL);
        text(r, "PROFILES", x + 6, y + 3, DIM);
        y += ROW;
        for (final String name : manager.profiles()) {
            if (y > r.guiHeight() - 3 * ROW) break;
            boolean over = in(mx, my, x, y, SIDEBAR, ROW);
            r.fillRect(x, y, SIDEBAR, ROW, over ? HOVER : PANEL);
            text(r, fit(r, name, SIDEBAR - 14), x + 8, y + 3, over ? TEXT : MUTED);
            hit("profile:" + name, x, y, SIDEBAR, ROW, (b, ax, ay) -> {
                say(b == 1 ? manager.deleteProfile(name) : manager.loadProfile(name));
                changed.run();
            });
            if (over) hint = "Left click: load " + name + ". Right click: delete it";
            y += ROW;
        }
        boolean over = in(mx, my, x, y, SIDEBAR, ROW);
        r.fillRect(x, y, SIDEBAR, ROW, profileFocus ? SUB : over ? HOVER : PANEL);
        text(r, profileFocus ? fit(r, buffer + "_", SIDEBAR - 14) : "+ Save profile", x + 8, y + 3, profileFocus ? TEXT : ACCENT);
        if (profileFocus) r.fillRect(x + 6, y + ROW - 2, SIDEBAR - 12, 1, ACCENT);
        hit("text:profile", x, y, SIDEBAR, ROW, (b, ax, ay) -> {
            editing = null;
            profileFocus = true;
            buffer = "";
        });
        if (over) hint = "Saves every module, setting and key under a name (Enter to save)";
        y += ROW;
        r.fillRect(x, y, SIDEBAR, 4, PANEL);
        r.fillRect(x, bodyTop, 1, y + 4 - bodyTop, 0x30FFFFFF);
        return hint;
    }

    private void place(Panel p) {
        int n = 0;
        for (Panel o : panels.values()) {
            if (o.placed) n++;
        }
        p.x = 6 + SIDEBAR + 8 + 14 * n;
        p.y = TOP + 14 * n;
        p.placed = true;
    }

    private String panel(Renderer2D r, final Panel p, int mx, int my) {
        String hint = null;
        int x = p.x;
        int y = p.y;
        List<Module> mods = modules(p.category);
        r.fillRect(x, y, W, ROW + 4, HEADER);
        text(r, title(p.category), x + 6, y + 5, TEXT);
        String count = enabledCount(p.category) + "/" + mods.size();
        text(r, p.open ? count : count + " +", x + W - 6 - r.textWidth(p.open ? count : count + " +"), y + 5, DIM);
        r.fillRect(x, y + ROW + 3, W, 1, ACCENT);
        hit("header:" + p.category.name(), x, y, W, ROW + 4, (b, ax, ay) -> {
            if (b == 1) {
                p.open = !p.open;
            } else {
                dragged = p;
                dragDx = ax - p.x;
                dragDy = ay - p.y;
            }
        });
        if (in(mx, my, x, y, W, ROW + 4)) hint = "Drag to move. Right click: fold";
        y += ROW + 4;
        if (!p.open) return hint;
        int bottom = r.guiHeight() - 4;
        int skip = p.scroll;
        if (mods.isEmpty()) {
            r.fillRect(x, y, W, ROW + 4, PANEL);
            text(r, search.isEmpty() ? "Nothing on this version" : "No match", x + 6, y + 5, DIM);
            return hint;
        }
        for (final Module m : mods) {
            int rows = 1 + (expanded.contains(m) ? settings(m).size() + (manager.userBind(m).isEmpty() ? 1 : 2) : 0);
            for (int i = 0; i < rows; i++) {
                int ry = y - skip;
                if (ry >= p.y + ROW + 4 && ry + ROW <= bottom) {
                    String h = i == 0 ? moduleRow(r, m, x, ry, mx, my) : subRow(r, m, i - 1, x, ry, mx, my);
                    if (h != null) hint = h;
                }
                y += ROW;
            }
        }
        int end = Math.min(y - skip, bottom);
        if (end > p.y + ROW + 4) r.fillRect(x, end, W, 2, PANEL);
        if (y - skip > bottom) text(r, "...", x + W / 2 - 4, bottom - 8, MUTED);
        p.scroll = Math.max(0, Math.min(p.scroll, y - (p.y + ROW + 4) - ROW));
        return hint;
    }

    private String moduleRow(Renderer2D r, final Module m, int x, int y, int mx, int my) {
        boolean over = in(mx, my, x, y, W, ROW);
        boolean on = m.isEnabled();
        r.fillRect(x, y, W, ROW, on ? (over ? ACTIVE_HOVER : ACTIVE) : (over ? HOVER : PANEL));
        text(r, fit(r, m.name(), W - 34), x + 6, y + 3, on ? DARK_TEXT : TEXT);
        String key = manager.effectiveKey(m);
        int dotsX = x + W - 8;
        if (key != null) text(r, key, dotsX - 4 - r.textWidth(key), y + 3, on ? 0xFF6A6A78 : DIM);
        int dot = on ? 0xFF6A6A78 : (expanded.contains(m) ? ACCENT : MUTED);
        for (int i = 0; i < 3; i++) r.fillRect(dotsX, y + 3 + i * 3, 2, 2, dot);
        hit("dots:" + m.name(), dotsX - 3, y, 10, ROW, (b, ax, ay) -> expand(m));
        hit("module:" + m.name(), x, y, W - 11, ROW, (b, ax, ay) -> {
            if (b == 1) {
                expand(m);
                return;
            }
            if (m.isEnabled()) {
                manager.disable(m.name());
            } else {
                String why = manager.enable(m.name());
                if (why != null) say(m.name() + ": " + why);
            }
            changed.run();
        });
        if (!over) return null;
        String err = m.lastError();
        return err != null && !on ? m.name() + " stopped: " + err : m.description();
    }

    private void expand(Module m) {
        if (!expanded.remove(m)) expanded.add(m);
    }

    private String subRow(Renderer2D r, final Module m, int index, int x, int y, int mx, int my) {
        boolean over = in(mx, my, x, y, W, ROW);
        r.fillRect(x, y, W, ROW, over ? 0xFF1F1F28 : SUB);
        r.fillRect(x, y, 2, ROW, 0xFF2A2A36);
        List<Setting<?>> list = settings(m);
        if (index < list.size()) return settingRow(r, m, list.get(index), x, y, over);
        if (index == list.size()) {
            text(r, "Key", x + 8, y + 3, MUTED);
            String key = manager.effectiveKey(m);
            String v = binding == m ? "press F1-F12" : key == null ? "none" : key;
            text(r, v, x + W - 6 - r.textWidth(v), y + 3, binding == m ? ACCENT : TEXT);
            hit("bind:" + m.name(), x, y, W, ROW, (b, ax, ay) -> {
                if (b == 1) {
                    manager.setUserBind(m, "", false);
                    binding = null;
                    changed.run();
                } else {
                    binding = binding == m ? null : m;
                }
            });
            return over ? "Click, then press F1 to F12 or Insert. Right click or Delete: no key" : null;
        }
        text(r, "Mode", x + 8, y + 3, MUTED);
        final boolean hold = manager.holdMode(m);
        String v = hold ? "Hold" : "Toggle";
        text(r, v, x + W - 6 - r.textWidth(v), y + 3, TEXT);
        hit("mode:" + m.name(), x, y, W, ROW, (b, ax, ay) -> {
            manager.setUserBind(m, manager.userBind(m), !hold);
            changed.run();
        });
        return over ? "Toggle: the key switches the module. Hold: on only while the key is down" : null;
    }

    private String settingRow(Renderer2D r, Module m, final Setting<?> s, int x, int y, boolean over) {
        String label = label(m, s);
        boolean slider = s.kind() == Setting.Kind.INT || s.kind() == Setting.Kind.DECIMAL;
        text(r, fit(r, label, W - 50), x + 8, slider ? y + 1 : y + 3, MUTED);   // a slider row keeps its bottom for the bar
        switch (s.kind()) {
            case BOOL: {
                boolean on = "true".equals(s.serialize());
                int sx = x + W - 18;
                r.fillRect(sx, y + 4, 12, 6, on ? ACCENT : DIM);
                r.fillRect(on ? sx + 7 : sx + 1, y + 5, 4, 4, 0xFFFFFFFF);
                hit("setting:" + s.key(), x, y, W, ROW, (b, ax, ay) -> {
                    s.deserialize(on ? "false" : "true");
                    changed.run();
                });
                break;
            }
            case INT:
            case DECIMAL: {
                String v = value(s);
                text(r, v, x + W - 6 - r.textWidth(v), y + 1, sliding == s ? ACCENT : TEXT);
                final int bx = x + 8;
                final int bw = W - 14;
                double frac = s.max() > s.min() ? (Double.parseDouble(s.serialize()) - s.min()) / (s.max() - s.min()) : 0;
                r.fillRect(bx, y + ROW - 2, bw, 1, DIM);
                r.fillRect(bx, y + ROW - 2, (int) Math.round(bw * frac), 1, ACCENT);
                r.fillRect(bx + (int) Math.round(bw * frac) - 1, y + ROW - 3, 2, 3, 0xFFFFFFFF);
                hit("setting:" + s.key(), x, y, W, ROW, (b, ax, ay) -> {
                    sliding = s;
                    slideX = bx;
                    slideW = bw;
                    slide(ax);
                });
                break;
            }
            case CHOICE: {
                String v = pretty(s.serialize());
                text(r, v, x + W - 6 - r.textWidth(v), y + 3, TEXT);
                hit("setting:" + s.key(), x, y, W, ROW, (b, ax, ay) -> {
                    Object[] o = s.options();
                    int i = 0;
                    while (i < o.length && !o[i].toString().equals(s.serialize())) i++;
                    int next = ((b == 1 ? i - 1 : i + 1) % o.length + o.length) % o.length;
                    s.deserialize(((Enum<?>) o[next]).name());
                    changed.run();
                });
                break;
            }
            case STRING:
            default: {
                boolean typing = editing == s;
                String v = typing ? buffer + "_" : s.serialize().isEmpty() ? "-" : s.serialize();
                v = fit(r, v, W - 14 - Math.min(r.textWidth(label), W / 2));
                text(r, v, x + W - 6 - r.textWidth(v), y + 3, typing ? ACCENT : TEXT);
                hit("text:" + s.key(), x, y, W, ROW, (b, ax, ay) -> {
                    if (editing != null || profileFocus) commitText();
                    editing = s;
                    buffer = s.serialize();
                });
                break;
            }
        }
        return over ? m.name() + " / " + label + " = " + s.serialize() : null;
    }

    private void slide(int mx) {
        double f = slideW <= 0 ? 0 : Math.max(0, Math.min(1, (mx - slideX) / (double) slideW));
        double v = sliding.min() + f * (sliding.max() - sliding.min());
        if (sliding.kind() == Setting.Kind.INT) {
            sliding.deserialize(Long.toString(Math.round(v)));
        } else {
            double range = sliding.max() - sliding.min();
            double step = range <= 2 ? 0.01 : range <= 20 ? 0.1 : 1;
            sliding.deserialize(Double.toString(Math.round(v / step) * step));
        }
    }

    private void footer(Renderer2D r, String hint) {
        int y = r.guiHeight() - ROW - 2;
        String line = toast != null && System.nanoTime() < toastUntil ? toast : hint;
        if (line == null) line = "Left click: on/off   Right click: settings   Right Shift: close";
        line = fit(r, line, r.guiWidth() - 16);
        int w = r.textWidth(line) + 10;
        int x = (r.guiWidth() - w) / 2;
        r.fillRect(x, y, w, ROW, PANEL);
        r.fillRect(x, y, 2, ROW, ACCENT);
        text(r, line, x + 6, y + 3, line.equals(toast) ? TEXT : MUTED);
    }

    // --- text fields

    private void commitText() {
        if (profileFocus) {
            if (!buffer.trim().isEmpty()) say(manager.saveProfile(buffer.trim()));
        } else if (editing != null && !editing.deserialize(buffer)) {
            say("invalid value for " + editing.key());
        }
        editing = null;
        profileFocus = false;
        buffer = "";
        changed.run();
    }

    private void cancelText() {
        editing = null;
        profileFocus = false;
        buffer = "";
    }

    // --- data

    /** The modules of a category this version can run, filtered by the search. */
    List<Module> modules(Category c) {
        List<Module> list = new ArrayList<Module>();
        String q = search.trim().toLowerCase(Locale.ROOT);
        for (Module m : manager.all()) {
            if (m.category() != c || manager.refusal(m) != null) continue;
            if (!q.isEmpty() && !m.name().toLowerCase(Locale.ROOT).contains(q) && !m.description().toLowerCase(Locale.ROOT).contains(q)) continue;
            list.add(m);
        }
        return list;
    }

    /** The settings of a module the GUI edits: all but its on/off state, its key and key mode (those have their own rows). */
    List<Setting<?>> settings(Module m) {
        String prefix = m.name().toLowerCase(Locale.ROOT) + ".";
        List<Setting<?>> list = new ArrayList<Setting<?>>();
        for (Setting<?> s : manager.config().all()) {
            String k = s.key();
            if (k.startsWith(prefix) && !k.equals(prefix + "enabled") && !k.equals(prefix + "bind") && !k.equals(prefix + "hold")) list.add(s);
        }
        return list;
    }

    private int enabledCount(Category c) {
        int n = 0;
        for (Module m : manager.all()) {
            if (m.category() == c && m.isEnabled()) n++;
        }
        return n;
    }

    static String title(Category c) {
        switch (c) {
            case PVP:
                return "Combat";
            case SPEEDRUN:
                return "Speedrun";
            case FARM:
                return "Farm";
            case COSMETICS:
                return "Cosmetics";
            case MISC:
            default:
                return "Misc";
        }
    }

    static String label(Module m, Setting<?> s) {
        String k = s.key().substring(m.name().length() + 1);
        return pretty(k.replace('_', ' ').replace('.', ' ').replace('-', ' '));
    }

    static String pretty(String s) {
        if (s.isEmpty()) return s;
        String lower = s.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    static String value(Setting<?> s) {
        if (s.kind() != Setting.Kind.DECIMAL) return s.serialize();
        String v = String.format(Locale.ROOT, "%.2f", Double.parseDouble(s.serialize()));
        while (v.contains(".") && (v.endsWith("0") || v.endsWith("."))) v = v.substring(0, v.length() - 1);
        return v;
    }

    private void say(String line) {
        toast = line;
        toastUntil = System.nanoTime() + 3_000_000_000L;
    }

    // --- drawing helpers

    private void hit(String id, int x, int y, int w, int h, Action a) {
        building.add(new Hit(id, x, y, w, h, a));
    }

    private static void text(Renderer2D r, String s, int x, int y, int color) {
        r.drawText(s, x, y, color, false);
    }

    private static String fit(Renderer2D r, String s, int max) {
        if (r.textWidth(s) <= max) return s;
        String dots = "..";
        int n = s.length();
        while (n > 0 && r.textWidth(s.substring(0, n) + dots) > max) n--;
        return s.substring(0, n) + dots;
    }

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(Math.max(lo, hi), v));
    }

    // --- for the checks

    /** The area of the last frame with this id ("module:Reach", "dots:Reach", "setting:reach.range", "bind:Reach"...), or null. */
    public Hit area(String id) {
        for (Hit h : hits) {
            if (h.id.equals(id)) return h;
        }
        return null;
    }

    public boolean isExpanded(Module m) {
        return expanded.contains(m);
    }
}
