package skidded.platform;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.Config;
import skidded.core.event.EventBus;
import skidded.core.math.BlockPos;
import skidded.core.module.Capability;
import skidded.core.module.Host;
import skidded.core.module.Key;
import skidded.core.module.ModuleManager;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;
import skidded.core.render.RenderProbe;
import skidded.core.render.Renderer2D;
import skidded.platform.host.ClientHost;
import skidded.platform.host.ClientPacketPort;
import skidded.platform.render.FramebufferReader;

/**
 * Marker of the matrix smoke. Each version's mixin calls it at three moments: the title screen is ready
 * (menuReached), the title screen is drawn (screenRendered), the frame is complete (frameEnd). With -Dskidded.smoke.exit=true
 * (set by -Pskidded.smoke), the module manager activates itself from the menu (whatever its range and the host's capabilities
 * allow), the render probe draws on the title screen and checks the displayed pixels, then the marker checks the
 * mixin targets and returns the modules line before requesting a normal game shutdown; without it, nothing else happens
 * than the two menu lines. Strict Java 8: shared by all versions.
 */
public final class SmokeMarker {
    public static final String MENU = "[skidded-smoke] menu";
    public static final String PACKET_PORT = "[skidded-smoke] packet-port connected=";
    public static final String RENDER = "[skidded-smoke] ";
    private static final String MIXIN_CONFIG = "skidded-platform.mixins.json";
    private static final String CHAT_PROBE = "[skidded-probe] chat";
    private static final int TICKS_REQUIRED = 5;   // ticks seen since the menu: proves the tick hook is wired
    private static final boolean EXIT = Boolean.getBoolean("skidded.smoke.exit");
    // The title screen settles before the probe: the loading logo fade (1.16 and later) and the title widgets' fade
    // would cover or dim the drawing for about a second.
    private static final int SETTLE_FRAMES = 120;
    private static final int FRAME_LIMIT = 600;   // frames awaited between the menu and the probe before giving up

    private enum Stage { WAITING, DRAW, VERIFY, DONE }

    private static Stage stage = Stage.WAITING;
    private static RenderProbe.Plan plan;
    private static ModuleManager.SelfTest selfTest;
    private static int ticksAtMenu;
    private static int chatSeen;
    private static boolean inputOk;
    private static boolean idleOk;
    private static int frames;

    private SmokeMarker() {
    }

    /** The title screen is ready. Called twice under 1.20.4 and 1.21.11: only the first call counts. */
    public static void menuReached() {
        if (stage != Stage.WAITING) return;
        System.out.println(MENU);
        // the version's host loads and reads its state: out of game it must answer false, and throwing would fail the smoke
        System.out.println(PACKET_PORT + new ClientPacketPort().isConnected());
        System.out.flush();
        if (EXIT) {
            selfTest = Platform.manager().selfTest();
            ticksAtMenu = Platform.ticks();
            // an unbracketed chat message must reach the modules once, and only once: the incoming chat hook is applied and reads the right text
            Platform.bus().subscribe(PacketEvent.class, new EventBus.Listener<PacketEvent>() {
                @Override
                public void on(PacketEvent event) {
                    if (event.packet() instanceof ChatPacket && ((ChatPacket) event.packet()).text.equals(CHAT_PROBE)) chatSeen++;
                }
            });
            new ClientHost().probeChat(CHAT_PROBE);
            // INPUT: a held key reads as held, a released one as released (the options exist from the menu, no game needed)
            Host host = Platform.manager().host();
            if (host.capabilities().contains(Capability.INPUT)) {
                host.hold(Key.JUMP, true);
                boolean held = host.isDown(Key.JUMP);
                host.hold(Key.JUMP, false);
                inputOk = held && !host.isDown(Key.JUMP);
            }
            // out of game, each host read answers "nothing" instead of throwing: a module active from the menu must not crash the game
            try {
                idleOk = !host.inWorld() && host.player() == null && host.entities().isEmpty() && host.block(new BlockPos(0, 64, 0)) == null
                        && host.crosshairEntity() == null && host.crosshairBlock() == null && host.latencyMillis() == -1 && host.container() == null;
            } catch (RuntimeException e) {
                idleOk = false;
            }
        }
        stage = EXIT ? Stage.DRAW : Stage.DONE;
    }

    /** True when the probe is waiting to be drawn: the mixin builds its renderer only then. */
    public static boolean drawing() {
        return stage == Stage.DRAW && frames >= SETTLE_FRAMES;
    }

    /** The title screen is drawn: in smoke mode, the probe draws on top, once. */
    public static void screenRendered(Renderer2D renderer) {
        if (!drawing()) return;
        plan = RenderProbe.draw(renderer);
        stage = Stage.VERIFY;
    }

    /** The frame is complete, before the buffer swap. Returns true when the game must stop. */
    public static boolean frameEnd(int framebufferWidth, int framebufferHeight) {
        if (stage == Stage.VERIFY) {
            stage = Stage.DONE;
            System.out.println(RENDER + RenderProbe.verify(plan, new FramebufferReader(framebufferWidth, framebufferHeight)).line());
            System.out.println(RENDER + mixinAudit());
            System.out.println(RENDER + "chat-in received=" + chatSeen + (chatSeen == 1 ? " ok" : " KO"));
            System.out.println(RENDER + "host input=" + (inputOk ? "ok" : "KO") + " idle=" + (idleOk ? "ok" : "KO"));
            System.out.println(RENDER + selfTest.finish(Platform.ticks() - ticksAtMenu >= TICKS_REQUIRED));
            System.out.flush();
            return true;
        }
        if (stage == Stage.DRAW && ++frames > FRAME_LIMIT) {
            stage = Stage.DONE;
            System.out.println(RENDER + "render timeout: the probe could not draw");
            System.out.flush();
            return true;
        }
        return false;
    }

    /**
     * Loads one by one the targets of our mixin configuration: a mixin on a class the menu has not loaded yet
     * is applied (or fails) only at that load, so without this it would fail silently until the game.
     */
    @SuppressWarnings("deprecation")   // shortcut: only public access to the already loaded config (Mixins.getConfigs() empties as soon as it is selected); if Mixin removes it, compilation says so
    private static String mixinAudit() {
        List<String> targets = new ArrayList<String>();
        List<String> failed = new ArrayList<String>();
        // this overload returns the object already registered for that name; the one taking a config source creates a new, empty one
        targets.addAll(Config.create(MIXIN_CONFIG, MixinEnvironment.getDefaultEnvironment()).getConfig().getTargets());
        Collections.sort(targets);
        for (String target : targets) {
            try {
                Class.forName(target, false, SmokeMarker.class.getClassLoader());
            } catch (Throwable e) {   // a mixin application error arrives as an Error, not an Exception
                failed.add(target + ":" + e.getClass().getSimpleName());
            }
        }
        return "mixins " + MIXIN_CONFIG + " targets=" + targets + " failed=" + failed + " " + (!targets.isEmpty() && failed.isEmpty() ? "ok" : "KO");
    }
}
