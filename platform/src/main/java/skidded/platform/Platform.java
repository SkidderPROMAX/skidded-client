package skidded.platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Random;
import skidded.core.config.Config;
import skidded.core.cosmetics.Avatar;
import skidded.core.cosmetics.AvatarState;
import skidded.core.event.EventBus;
import skidded.core.gui.ClickGui;
import skidded.core.module.AttackEvent;
import skidded.core.module.Host;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Modules;
import skidded.core.module.cosmetics.Cosmetics;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;
import skidded.core.net.VelocityPacket;
import skidded.core.render.Renderer2D;

/**
 * The entry point of the hooks: each version's mixins call only this class, which holds the module manager
 * and the version's event bus. No Minecraft type here: shared by all five versions. A hook never throws into the game.
 */
public final class Platform {
    /** Return values of velocity(): the game applies the server's velocity, or the one the modules changed, or none. */
    public static final int VELOCITY_KEEP = 0;
    public static final int VELOCITY_REPLACE = 1;
    public static final int VELOCITY_DROP = 2;

    private static final EventBus BUS = new EventBus();
    private static ModuleManager manager;
    private static Config config;
    private static Path configFile;
    private static int ticks;
    private static boolean broken;
    private static boolean ownOutput;   // a message the platform displays itself: no module reads it back
    private static boolean inChat;
    private static boolean inAttack;
    private static boolean avatarBroken;
    private static final AvatarState AVATAR_STATE = new AvatarState();
    private static ClickGui gui;
    private static boolean guiBroken;
    private static boolean guiKeyWasDown;

    private Platform() {
    }

    /** file: the settings file (null: neither read nor written, as in the smoke). */
    public static synchronized void init(Host host, Path file) {
        if (manager != null) throw new IllegalStateException("platform already initialized");
        Config c = new Config();
        // the client's files (config/skidded/...): a folder next to the settings file; without a file (smoke), no folder
        ModuleManager m = new ModuleManager(host, BUS, c, new Random(), file == null ? null : file.toAbsolutePath().getParent().resolve("skidded"));
        m.onKeyToggle(new Runnable() {
            @Override
            public void run() {
                save();   // as after a command: the modules' state survives a restart
            }
        });
        for (Module module : Modules.create()) m.register(module);
        if (file != null) {
            try {
                for (String problem : c.load(file)) System.err.println("[skidded] " + file + ": " + problem);
            } catch (IOException e) {
                System.err.println("[skidded] unreadable settings: " + e);
            }
            for (String refused : m.restoreFromConfig()) System.err.println("[skidded] module not restored: " + refused);
        }
        config = c;
        configFile = file;
        manager = m;
    }

    public static ModuleManager manager() {
        return manager;
    }

    public static EventBus bus() {
        return BUS;
    }

    /** Number of game ticks seen by the platform: the smoke uses it to know the tick hook is wired. */
    public static int ticks() {
        return ticks;
    }

    public static void tick() {
        ModuleManager m = manager;
        if (m == null || broken) return;
        ticks++;
        try {
            m.tick();
        } catch (RuntimeException | LinkageError e) {
            fault("tick", e);
        }
    }

    public static void render2D(Renderer2D renderer) {
        ModuleManager m = manager;
        if (m == null || broken) return;
        try {
            m.render2D(renderer);
        } catch (RuntimeException | LinkageError e) {
            fault("render2D", e);
        }
    }

    /** The reused state the player renderer fills before {@link #avatar}: no allocation per frame. Render thread only. */
    public static AvatarState avatarState() {
        return AVATAR_STATE;
    }

    /**
     * The local player's avatar posed for this frame, or null: the renderer then draws the vanilla model. An exception switches the
     * avatar off for the session (the vanilla model comes back), without shutting the rest of the platform down.
     */
    public static Avatar avatar(AvatarState state) {
        ModuleManager m = manager;
        if (m == null || broken || avatarBroken) return null;
        try {
            Module c = m.find("cosmetics");
            return c instanceof Cosmetics ? ((Cosmetics) c).avatar(state) : null;
        } catch (RuntimeException | LinkageError e) {
            avatarBroken = true;
            System.err.println("[skidded] avatar switched off: " + e);
            return null;
        }
    }

    /** The host brackets its own output (print) this way: it goes back through the chat hook, and modules must not recognize themselves in it. */
    public static void ownOutput(boolean on) {
        ownOutput = on;
    }

    /** A message was just displayed in the chat (plain text): modules receive it as an incoming ChatPacket. */
    public static void chatReceived(String text) {
        ModuleManager m = manager;
        if (m == null || broken || ownOutput || inChat || text == null) return;
        inChat = true;   // a module that replies by printing does not re-trigger the dispatch
        try {
            BUS.post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket(text)));
        } catch (RuntimeException | LinkageError e) {
            fault("chat", e);
        } finally {
            inChat = false;
        }
    }

    /**
     * The local player is about to attack the entity: true if a module cancels the attack. An attack launched by a module (Host.attack) also goes
     * through here, but does not re-trigger the dispatch: a module that reacts to an attack by attacking does not loop.
     */
    public static boolean attack(int entityId) {
        ModuleManager m = manager;
        if (m == null || broken || inAttack) return false;
        inAttack = true;
        try {
            AttackEvent event = new AttackEvent(entityId);
            BUS.post(event);
            return event.isCancelled();
        } catch (RuntimeException | LinkageError e) {
            fault("attack", e);
            return false;
        } finally {
            inAttack = false;
        }
    }

    /** The velocity the server imposes on the local player, in blocks per tick: VELOCITY_KEEP, REPLACE (read x, y, z from the packet) or DROP. */
    public static int velocity(VelocityPacket packet) {
        ModuleManager m = manager;
        if (m == null || broken) return VELOCITY_KEEP;
        try {
            PacketEvent event = new PacketEvent(PacketEvent.Direction.INBOUND, packet);
            BUS.post(event);
            if (event.isCancelled()) return VELOCITY_DROP;
            return packet.changed() ? VELOCITY_REPLACE : VELOCITY_KEEP;
        } catch (RuntimeException | LinkageError e) {
            fault("velocity", e);
            return VELOCITY_KEEP;
        }
    }

    /** A line typed by the player: true if it is a ".name" command, which the host must then not send to the server. */
    public static boolean command(String line) {
        ModuleManager m = manager;
        if (m == null || broken) return false;
        try {
            if (!m.command(line)) return false;
        } catch (RuntimeException | LinkageError e) {
            fault("command", e);
            return false;
        }
        save();
        return true;
    }

    public static void save() {
        if (configFile == null) return;
        try {
            config.save(configFile);
        } catch (IOException e) {
            System.err.println("[skidded] settings not written: " + e);
        }
    }

    // --- click GUI: each version's screen forwards its frame and input here. A GUI fault closes it for the session, never the game.

    /** Right Shift read each tick: true on the press that must open the click GUI (no other screen open). */
    public static boolean guiKey(boolean down, boolean screenOpen) {
        boolean was = guiKeyWasDown;
        guiKeyWasDown = down;
        return down && !was && !screenOpen && manager != null && !broken && !guiBroken;
    }

    /** Draws the GUI; false if it is broken: the screen then closes. */
    public static boolean guiRender(Renderer2D r, int mx, int my) {
        ClickGui g = gui();
        if (g == null) return false;
        try {
            g.render(r, mx, my);
            return true;
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
            return false;
        }
    }

    public static void guiClick(int mx, int my, int button) {
        ClickGui g = gui();
        try {
            if (g != null) g.mouseClicked(mx, my, button);
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
        }
    }

    public static void guiRelease(int mx, int my, int button) {
        ClickGui g = gui();
        try {
            if (g != null) g.mouseReleased(mx, my, button);
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
        }
    }

    public static void guiScroll(int mx, int my, double amount) {
        ClickGui g = gui();
        try {
            if (g != null) g.mouseScrolled(mx, my, amount);
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
        }
    }

    /** A key by portable name (see {@link #glfwKeyName}); true if the GUI used it, false to let the screen handle it (Escape closes). */
    public static boolean guiKeyPressed(String name) {
        ClickGui g = gui();
        if (g == null || name == null) return false;
        try {
            return g.keyPressed(name);
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
            return false;
        }
    }

    public static void guiChar(char c) {
        ClickGui g = gui();
        try {
            if (g != null) g.charTyped(c);
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
        }
    }

    public static void guiClosed() {
        ClickGui g = gui();
        try {
            if (g != null) g.closed();
        } catch (RuntimeException | LinkageError e) {
            guiFault(e);
        }
        save();
    }

    /** The GUI's name of a GLFW key (1.13+): F1-F12, INSERT, ESCAPE, ENTER, BACK, DELETE; null for the others. */
    public static String glfwKeyName(int code) {
        if (code >= 290 && code <= 301) return "F" + (code - 289);
        switch (code) {
            case 256:
                return "ESCAPE";
            case 257:
            case 335:
                return "ENTER";
            case 259:
                return "BACK";
            case 260:
                return "INSERT";
            case 261:
                return "DELETE";
            default:
                return null;
        }
    }

    /** The click GUI (null if the platform or the GUI is shut down); for the development screenshots. */
    public static ClickGui clickGui() {
        return gui();
    }

    private static synchronized ClickGui gui() {
        if (gui == null && manager != null && !broken && !guiBroken) {
            gui = new ClickGui(manager, new Runnable() {
                @Override
                public void run() {
                    save();
                }
            });
        }
        return guiBroken ? null : gui;
    }

    private static void guiFault(Throwable e) {
        guiBroken = true;
        System.err.println("[skidded] click GUI shut down: " + e);
    }

    // A fault of the manager itself (not of a module: those are isolated) shuts the platform down rather than crashing the game.
    private static void fault(String where, Throwable e) {
        broken = true;
        System.err.println("[skidded] platform shut down (" + where + "): " + e);
    }
}
