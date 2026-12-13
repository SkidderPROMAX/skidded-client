package skidded.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import skidded.core.config.Config;
import skidded.core.config.Setting;
import skidded.core.event.CancellableEvent;
import skidded.core.event.EventBus;
import skidded.core.math.BlockPos;
import skidded.core.math.MathUtil;
import skidded.core.math.Rotation;
import skidded.core.math.Vec3;
import skidded.core.net.PacketEvent;
import skidded.core.net.PacketPort;
import skidded.core.net.PlayerAction;
import skidded.core.render.PixelGrid;
import skidded.core.render.RenderProbe;
import skidded.core.render.Renderer2D;
import skidded.core.schedule.Scheduler;
import skidded.core.text.LegacyColor;
import skidded.core.text.Style;
import skidded.core.text.Text;

/**
 * Core self-check: run by each version's coreCheck task, under the game's JDK (8, 17 or 21), with only the mod's
 * classes as classpath. A false condition throws AssertionError: the exit code is then non-zero.
 */
public final class CoreCheck {
    private static int checks;

    private CoreCheck() {
    }

    static void check(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    static void near(double expected, double actual, String what) {
        check(Math.abs(expected - actual) < 1e-9, what + ": expected " + expected + ", got " + actual);
    }

    static void fails(Runnable action, String what) {
        checks++;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " : no exception");
    }

    public static void main(String[] args) throws IOException {
        identifiers();
        math();
        text();
        events();
        scheduler();
        config();
        packets();
        render();
        ModuleCheck.run();
        SpeedrunCheck.run();
        PvpCheck.run();
        FarmCheck.run();
        CosmeticsCheck.run();
        DiscordCheck.run();
        GuiCheck.run();
        System.out.println("[skidded-core] " + checks + " checks ok, java " + System.getProperty("java.specification.version"));
    }

    private static void identifiers() {
        Identifier ore = Identifier.parse("diamond_ore");
        check(ore.getNamespace().equals("minecraft") && ore.getPath().equals("diamond_ore"), "default namespace");
        check(ore.toString().equals("minecraft:diamond_ore"), "toString");
        check(Identifier.parse("skidded:module/aim").getPath().equals("module/aim"), "path with slash");
        check(Identifier.of("skidded", "aim").equals(Identifier.parse("skidded:aim")), "of == parse");
        check(Identifier.of("skidded", "aim").hashCode() == Identifier.parse("skidded:aim").hashCode(), "hashCode");
        check(Identifier.parse("a:b").compareTo(Identifier.parse("a:c")) < 0, "order by path");
        check(Identifier.parse("a:z").compareTo(Identifier.parse("b:a")) < 0, "order by namespace first");
        for (String bad : new String[] {"", ":x", "x:", "Maj:x", "a:b:c", "a b", "a:B"}) {
            check(Identifier.tryParse(bad) == null, "tryParse rejects " + bad);
        }
        check(Identifier.tryParse(null) == null, "tryParse(null)");
        fails(() -> Identifier.parse("A"), "parse rejects an uppercase letter");
        fails(() -> Identifier.of("", "x"), "of rejects an empty namespace");
    }

    private static void math() {
        near(-170, MathUtil.wrapDegrees(190), "wrap 190");
        near(170, MathUtil.wrapDegrees(-190), "wrap -190");
        near(-180, MathUtil.wrapDegrees(180), "wrap 180 : upper bound excluded");
        near(-180, MathUtil.wrapDegrees(540), "wrap 540");
        near(-1, MathUtil.wrapDegrees(359), "wrap 359");
        near(725, MathUtil.continuousYaw(720, 5), "continuous yaw: 5 seen from 720 stays near 720");
        near(181.5, MathUtil.continuousYaw(180.5, -178.5), "continuous yaw: crossing north does not jump by 360");
        near(0, MathUtil.wrapDegrees(720), "wrap 720");
        check(MathUtil.floor(-0.5) == -1 && MathUtil.floor(1.9) == 1 && MathUtil.floor(-1.0) == -1 && MathUtil.floor(0.0) == 0, "floor");
        check(MathUtil.clamp(5, 0, 3) == 3 && MathUtil.clamp(-1, 0, 3) == 0 && MathUtil.clamp(2, 0, 3) == 2, "integer clamp");
        near(3, MathUtil.clamp(9.0, 0, 3), "decimal clamp, high");
        near(1.5, MathUtil.clamp(1.5, 0, 3), "decimal clamp, inside");
        near(5, MathUtil.lerp(0, 10, 0.5), "lerp");

        Vec3 a = new Vec3(1, 2, 3);
        Vec3 b = new Vec3(4, 5, 6);
        check(a.add(b).equals(new Vec3(5, 7, 9)), "add");
        check(a.add(1, 1, 1).equals(new Vec3(2, 3, 4)), "add components");
        check(b.subtract(a).equals(new Vec3(3, 3, 3)), "subtract");
        check(a.scale(2).equals(new Vec3(2, 4, 6)) && a.negate().equals(new Vec3(-1, -2, -3)), "scale, negate");
        near(32, a.dot(b), "dot");
        check(new Vec3(1, 0, 0).cross(new Vec3(0, 1, 0)).equals(new Vec3(0, 0, 1)), "cross");
        near(5, new Vec3(3, 4, 0).length(), "length");
        near(25, new Vec3(3, 4, 0).lengthSquared(), "lengthSquared");
        near(5, new Vec3(3, 99, 4).horizontalLength(), "horizontalLength");
        near(5, Vec3.ZERO.distanceTo(new Vec3(3, 4, 0)), "distanceTo");
        near(25, Vec3.ZERO.distanceSquaredTo(new Vec3(3, 4, 0)), "distanceSquaredTo");
        near(1, new Vec3(3, 4, 12).normalize().length(), "normalize");
        check(Vec3.ZERO.normalize().equals(Vec3.ZERO), "normalize of the zero vector");
        check(a.lerp(b, 0.5).equals(new Vec3(2.5, 3.5, 4.5)), "vector lerp");
        check(a.hashCode() == new Vec3(1, 2, 3).hashCode() && !a.equals(b), "equals, hashCode");

        BlockPos p = BlockPos.containing(new Vec3(-0.5, 64.2, 1.9));
        check(p.equals(new BlockPos(-1, 64, 1)), "containing rounds down");
        check(p.offset(1, 1, 1).equals(new BlockPos(0, 65, 2)), "offset");
        check(new BlockPos(0, 0, 0).center().equals(new Vec3(0.5, 0.5, 0.5)), "center");
        near(25, new BlockPos(0, 0, 0).distanceSquared(new BlockPos(3, 4, 0)), "distanceSquared");
        check(new BlockPos(Integer.MIN_VALUE, 0, 0).distanceSquared(new BlockPos(Integer.MAX_VALUE, 0, 0)) > 1.8e19, "distanceSquared without overflow");
        check(new BlockPos(-1, 0, -17).chunkX() == -1 && new BlockPos(-1, 0, -17).chunkZ() == -2, "negative chunk");
        check(new BlockPos(16, 0, 15).chunkX() == 1 && new BlockPos(16, 0, 15).chunkZ() == 0, "positive chunk");
        check(new BlockPos(1, 2, 3).hashCode() == new BlockPos(1, 2, 3).hashCode() && !new BlockPos(1, 2, 3).equals(new BlockPos(3, 2, 1)), "BlockPos equals, hashCode");

        Rotation r = Rotation.of(190, 100);
        near(-170, r.yaw, "normalized yaw");
        near(90, r.pitch, "clamped pitch");
        direction(0, 0, 0, 0, 1, "south");
        direction(90, 0, -1, 0, 0, "west");
        direction(-90, 0, 1, 0, 0, "east");
        direction(0, -90, 0, 1, 0, "up");
        direction(0, 90, 0, -1, 0, "down");
        for (double yaw : new double[] {-179, -90, -45, 0, 30, 90, 179}) {
            for (double pitch : new double[] {-80, -30, 0, 45, 89}) {
                Rotation back = Rotation.fromDirection(Rotation.of(yaw, pitch).toDirection());
                near(yaw, back.yaw, "round trip yaw " + yaw + "/" + pitch);
                near(pitch, back.pitch, "round trip pitch " + yaw + "/" + pitch);
            }
        }
        check(Rotation.fromDirection(Vec3.ZERO).equals(Rotation.of(0, 0)), "zero direction");
        near(20, Rotation.of(170, 0).yawDeltaTo(Rotation.of(-170, 0)), "yaw gap by the shortest path");
        near(-20, Rotation.of(-170, 0).yawDeltaTo(Rotation.of(170, 0)), "reverse yaw gap");
        near(5, Rotation.of(0, 0).angleTo(Rotation.of(3, 4)), "angleTo");
    }

    private static void direction(double yaw, double pitch, double x, double y, double z, String what) {
        Vec3 d = Rotation.of(yaw, pitch).toDirection();
        near(x, d.x, "direction " + what + " x");
        near(y, d.y, "direction " + what + " y");
        near(z, d.z, "direction " + what + " z");
    }

    private static void text() {
        check(Text.literal("abc").plain().equals("abc") && Text.literal("").equals(Text.empty()), "literal");
        Text base = Text.literal("a");
        base.append("b");
        check(base.plain().equals("a"), "append does not modify the original");
        check(Text.colored("Red", LegacyColor.RED.rgb).toLegacy().equals("\u00A7cRed"), "toLegacy of a color");

        Text t = Text.parseLegacy("\u00A7cRed\u00A7r plain \u00A7l\u00A7nBold");
        check(t.plain().equals("Red plain Bold"), "plain after parse");
        check(t.spans().size() == 3, "three pieces");
        check(t.spans().get(0).style.rgb == LegacyColor.RED.rgb, "red");
        check(t.spans().get(1).style.equals(Style.NONE), "r resets");
        check(t.spans().get(2).style.bold && t.spans().get(2).style.underline && !t.spans().get(2).style.hasColor(), "cumulated attributes");
        check(Text.parseLegacy(t.toLegacy()).equals(t), "round trip parse then toLegacy");
        check(Text.stripLegacy("\u00A7cHello \u00A7lWorld\u00A7r!").equals("Hello World!"), "stripLegacy");
        check(Text.parseLegacy("\u00A7cRed\u00A7lBold").spans().get(1).style.rgb == LegacyColor.RED.rgb, "an attribute keeps the color");
        check(!Text.parseLegacy("\u00A7lBold\u00A7cRed").spans().get(1).style.bold, "a color resets the attributes");
        check(Text.parseLegacy("a\u00A7zb").plain().equals("ab"), "unknown code ignored");
        check(Text.parseLegacy("fin\u00A7").plain().equals("fin\u00A7"), "trailing section sign kept");
        check(LegacyColor.nearest(0xFE5454) == LegacyColor.RED && LegacyColor.nearest(0x000001) == LegacyColor.BLACK, "closest color");
        check(LegacyColor.byCode('A') == LegacyColor.GREEN && LegacyColor.byCode('z') == null, "byCode");
        check(Text.colored("x", 0xFF0000).toLegacy().equals("\u00A74x"), "RGB outside the palette: the closest");
        check(Text.literal("a").append("b").append(Text.colored("c", 0x55FF55)).toLegacy().equals("ab\u00A7ac"), "append then toLegacy");
        check(Text.colored("x", 0x55FF55).append("y").toLegacy().equals("\u00A7ax\u00A7ry"), "reset after a styled piece");
    }

    static class Ping extends CancellableEvent {
    }

    static final class SubPing extends Ping {
    }

    static final class Pong {
    }

    private static void events() {
        final StringBuilder order = new StringBuilder();
        EventBus bus = new EventBus();
        bus.subscribe(Ping.class, EventBus.LOW, e -> order.append('l'));
        bus.subscribe(Ping.class, EventBus.HIGH, e -> order.append('h'));
        bus.subscribe(Ping.class, e -> order.append('1'));
        bus.subscribe(Ping.class, e -> order.append('2'));
        bus.subscribe(Ping.class, EventBus.HIGHEST, e -> order.append('H'));
        Ping ping = new Ping();
        check(bus.post(ping) == ping, "post returns the event");
        check(order.toString().equals("Hh12l"), "order: decreasing priority, then subscription (" + order + ")");

        order.setLength(0);
        bus.post(new SubPing());
        bus.post(new Pong());
        check(order.length() == 0, "exact class: neither subclass nor other class");

        final int[] count = new int[1];
        EventBus.Subscription once = bus.subscribe(Pong.class, e -> count[0]++);
        bus.subscribe(Pong.class, e -> count[0] += 10);
        bus.post(new Pong());
        once.cancel();
        once.cancel();
        bus.post(new Pong());
        check(count[0] == 1 + 10 + 10, "unsubscribe, and no effect the second time (" + count[0] + ")");

        EventBus second = new EventBus();
        final boolean[] sawCancelled = new boolean[1];
        second.subscribe(Ping.class, EventBus.HIGH, e -> e.cancel());
        second.subscribe(Ping.class, e -> sawCancelled[0] = e.isCancelled());
        check(second.post(new Ping()).isCancelled() && sawCancelled[0], "cancellation visible to the following listeners and to the emitter");

        EventBus failing = new EventBus();
        final Object[] reported = new Object[2];
        failing.setErrorHandler((event, error) -> {
            reported[0] = event;
            reported[1] = error;
        });
        final boolean[] after = new boolean[1];
        failing.subscribe(Pong.class, EventBus.HIGH, e -> {
            throw new IllegalStateException("probe");
        });
        failing.subscribe(Pong.class, e -> after[0] = true);
        Pong pong = new Pong();
        failing.post(pong);
        check(after[0] && reported[0] == pong && reported[1] instanceof IllegalStateException, "an exception does not stop the following listeners");

        final EventBus growing = new EventBus();
        final int[] calls = new int[2];
        growing.subscribe(Pong.class, e -> {
            calls[0]++;
            if (calls[0] == 1) growing.subscribe(Pong.class, x -> calls[1]++);
        });
        growing.post(new Pong());
        check(calls[0] == 1 && calls[1] == 0, "subscription during an emission: not in the current emission");
        growing.post(new Pong());
        check(calls[0] == 2 && calls[1] == 1, "subscription during an emission: in the next one");

        EventBus twice = new EventBus();
        final int[] n = new int[1];
        EventBus.Listener<Pong> same = e -> n[0]++;
        EventBus.Subscription first = twice.subscribe(Pong.class, same);
        twice.subscribe(Pong.class, same);
        twice.post(new Pong());
        first.cancel();
        twice.post(new Pong());
        check(n[0] == 3, "the same listener subscribed twice: one unsubscribe removes only one (" + n[0] + ")");
        check(new EventBus().post(new Pong()) != null, "emission without listener");
    }

    private static void ticks(Scheduler scheduler, int count) {
        for (int i = 0; i < count; i++) scheduler.tick();
    }

    private static void scheduler() {
        final Scheduler scheduler = new Scheduler();
        final StringBuilder log = new StringBuilder();
        scheduler.runLater(0, () -> log.append('a'));
        scheduler.runLater(1, () -> log.append('b'));
        scheduler.runLater(3, () -> log.append('c'));
        check(scheduler.pending() == 3 && log.length() == 0, "nothing before the first tick");
        ticks(scheduler, 1);
        check(log.toString().equals("ab"), "0 counts as 1, registration order (" + log + ")");
        ticks(scheduler, 1);
        check(log.toString().equals("ab"), "not before the due time");
        ticks(scheduler, 1);
        check(log.toString().equals("abc") && scheduler.pending() == 0, "on the third tick (" + log + ")");

        final Scheduler repeating = new Scheduler();
        final int[] runs = new int[1];
        final Scheduler.Task every = repeating.runEvery(2, 3, () -> runs[0]++);
        ticks(repeating, 1);
        check(runs[0] == 0, "repeating: not before the delay");
        ticks(repeating, 1);
        check(runs[0] == 1, "repeating: first run on tick 2");
        ticks(repeating, 2);
        check(runs[0] == 1, "repeating: period of 3");
        ticks(repeating, 1);
        check(runs[0] == 2, "repeating: second run on tick 5");
        ticks(repeating, 3);
        check(runs[0] == 3, "repeating: third run on tick 8");
        every.cancel();
        ticks(repeating, 6);
        check(runs[0] == 3 && every.isCancelled(), "repeating canceled");

        final Scheduler cancelling = new Scheduler();
        final boolean[] ran = new boolean[1];
        cancelling.runLater(1, () -> ran[0] = true).cancel();
        ticks(cancelling, 2);
        check(!ran[0] && cancelling.pending() == 0, "canceled before the due time");

        final Scheduler nested = new Scheduler();
        final int[] depth = new int[1];
        nested.runLater(1, () -> {
            depth[0]++;
            nested.runLater(0, () -> depth[0] += 10);
        });
        ticks(nested, 1);
        check(depth[0] == 1, "a task requested during tick() does not run in that tick");
        ticks(nested, 1);
        check(depth[0] == 11, "it runs on the next tick");

        final Scheduler failing = new Scheduler();
        final Throwable[] error = new Throwable[1];
        failing.setErrorHandler(e -> error[0] = e);
        final int[] after = new int[1];
        final int[] throwing = new int[1];
        failing.runEvery(1, 1, () -> {
            throwing[0]++;
            throw new IllegalStateException("probe");
        });
        failing.runLater(1, () -> after[0]++);
        ticks(failing, 3);
        check(error[0] instanceof IllegalStateException && throwing[0] == 1 && after[0] == 1, "exception: canceled, the others continue");

        final Scheduler self = new Scheduler();
        final int[] selfRuns = new int[1];
        final Scheduler.Task[] holder = new Scheduler.Task[1];
        holder[0] = self.runEvery(1, 1, () -> {
            if (++selfRuns[0] == 2) holder[0].cancel();
        });
        ticks(self, 5);
        check(selfRuns[0] == 2, "a repeating task can cancel itself");

        final Scheduler hop = new Scheduler();
        final Thread[] ranOn = new Thread[1];
        Thread other = new Thread(() -> hop.runLater(0, () -> ranOn[0] = Thread.currentThread()));
        other.start();
        try {
            other.join();
        } catch (InterruptedException e) {
            throw new AssertionError("interrupted");
        }
        check(ranOn[0] == null, "requested from another thread: not run right away");
        hop.tick();
        check(ranOn[0] == Thread.currentThread(), "requested from another thread: run in tick()");
    }

    enum Mode {
        SMOOTH, SNAP
    }

    private static void delete(Path path) throws IOException {
        if (Files.isDirectory(path)) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) delete(child);
            }
        }
        Files.deleteIfExists(path);
    }

    private static void config() throws IOException {
        Setting<Boolean> flag = Setting.bool("aim.enabled", true);
        Setting<Integer> cps = Setting.integer("clicker.cps", 8, 1, 20);
        Setting<Double> reach = Setting.decimal("reach.range", 3.0, 3.0, 6.0);
        Setting<String> prefix = Setting.string("chat.prefix", "[s]");
        Setting<Mode> mode = Setting.choice("aim.mode", Mode.SMOOTH);
        check(flag.get() && cps.get() == 8 && reach.get() == 3.0 && prefix.get().equals("[s]") && mode.get() == Mode.SMOOTH, "default values");
        check(flag.isDefault(), "isDefault");
        cps.set(99);
        reach.set(10.0);
        check(cps.get() == 20 && reach.get() == 6.0, "upper bound");
        cps.set(-5);
        reach.set(0.5);
        check(cps.get() == 1 && reach.get() == 3.0, "lower bound");
        check(Setting.integer("x", 50, 1, 20).get() == 20, "default brought back within the bounds");
        cps.reset();
        check(cps.get() == 8 && cps.isDefault(), "reset");
        fails(() -> Setting.bool("Cle Invalide", true), "invalid key");
        fails(() -> prefix.set(null), "null value");
        fails(() -> Setting.integer("k", 0, 5, 1), "reversed bounds");
        fails(() -> reach.set(Double.NaN), "NaN value");
        check(reach.get() == 3.0, "a rejected NaN leaves the value unchanged");
        fails(() -> Setting.decimal("k", Double.NaN, 0, 1), "NaN default");
        reach.set(Double.POSITIVE_INFINITY);
        check(reach.get() == 6.0, "infinity is clamped to the bound");
        reach.reset();

        Config config = new Config();
        config.register(flag);
        config.register(cps);
        config.register(reach);
        config.register(prefix);
        config.register(mode);
        fails(() -> config.register(Setting.bool("aim.enabled", false)), "key registered twice");
        check(config.find("aim.mode") == mode && config.find("absent") == null && config.all().size() == 5, "find, all");

        Path dir = Files.createTempDirectory("skidded-core");
        try {
            Path file = dir.resolve("sous-dossier").resolve("config.txt");
            check(config.load(file).isEmpty(), "missing file: no problem");
            flag.set(false);
            cps.set(12);
            reach.set(4.5);
            prefix.set("a=b\\c\nd\r e");
            mode.set(Mode.SNAP);
            config.save(file);
            check(!Files.exists(dir.resolve("sous-dossier").resolve("config.txt.tmp")), "no temporary file");
            byte[] first = Files.readAllBytes(file);
            config.save(file);
            check(Arrays.equals(first, Files.readAllBytes(file)), "deterministic write");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            check(lines.size() == 6 && lines.get(1).startsWith("aim.enabled=") && lines.get(2).startsWith("aim.mode=")
                    && lines.get(3).startsWith("chat.prefix=") && lines.get(5).startsWith("reach.range="), "one line per key, sorted");

            Config fresh = new Config();
            Setting<Boolean> flag2 = fresh.register(Setting.bool("aim.enabled", true));
            Setting<Integer> cps2 = fresh.register(Setting.integer("clicker.cps", 8, 1, 20));
            Setting<Double> reach2 = fresh.register(Setting.decimal("reach.range", 3.0, 3.0, 6.0));
            Setting<String> prefix2 = fresh.register(Setting.string("chat.prefix", "[s]"));
            Setting<Mode> mode2 = fresh.register(Setting.choice("aim.mode", Mode.SMOOTH));
            check(fresh.load(file).isEmpty(), "reread without problem");
            check(!flag2.get() && cps2.get() == 12 && reach2.get() == 4.5 && mode2.get() == Mode.SNAP, "values reread");
            check(prefix2.get().equals("a=b\\c\nd\r e"), "value with = \\ and line endings reread");

            Config partial = new Config();
            partial.register(Setting.bool("aim.enabled", true));
            partial.load(file);
            Path other = dir.resolve("autre.txt");
            partial.save(other);
            check(Files.readAllLines(other, StandardCharsets.UTF_8).size() == 6, "unclaimed keys are kept on write");
            Config later = new Config();
            later.load(other);
            Setting<Integer> cps3 = later.register(Setting.integer("clicker.cps", 8, 1, 20));
            check(cps3.get() == 12, "setting registered after load: value applied");

            Files.write(dir.resolve("abime.txt"), Arrays.asList("garbage", "# comment", "", "clicker.cps=abc", "aim.enabled=maybe",
                    "reach.range=99", "aim.mode=\u00C9norme", "chat.prefix=ok\r"), StandardCharsets.UTF_8);
            Config damaged = new Config();
            Setting<Integer> cps4 = damaged.register(Setting.integer("clicker.cps", 8, 1, 20));
            Setting<Boolean> flag4 = damaged.register(Setting.bool("aim.enabled", true));
            Setting<Double> reach4 = damaged.register(Setting.decimal("reach.range", 3.0, 3.0, 6.0));
            Setting<Mode> mode4 = damaged.register(Setting.choice("aim.mode", Mode.SMOOTH));
            List<String> problems = damaged.load(dir.resolve("abime.txt"));
            check(problems.size() == 4, "four problems reported : " + problems);
            check(cps4.get() == 8 && flag4.get() && mode4.get() == Mode.SMOOTH, "invalid value: default kept");
            check(reach4.get() == 6.0, "out of bounds: clamped to the bound, no problem reported");
        } finally {
            delete(dir);
        }
    }

    /** Fake host: records what the core sends, as each version's host will with the native packets. */
    static final class RecordingPort implements PacketPort {
        final List<String> sent = new ArrayList<String>();
        boolean connected;

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public void sendChat(String message) {
            require();
            sent.add("chat:" + message);
        }

        @Override
        public void sendAction(PlayerAction action) {
            require();
            sent.add("action:" + action);
        }

        private void require() {
            if (!connected) throw new IllegalStateException("outside a game");
        }
    }

    private static void packets() {
        check(PlayerAction.values().length == 4 && PlayerAction.valueOf("STOP_SNEAKING") == PlayerAction.STOP_SNEAKING, "player actions");
        RecordingPort port = new RecordingPort();
        check(!port.isConnected(), "outside a game");
        try {
            port.sendChat("x");
            throw new AssertionError("sendChat outside a game without exception");
        } catch (IllegalStateException expected) {
            checks++;
        }
        port.connected = true;
        port.sendChat("/seed");
        port.sendAction(PlayerAction.START_SPRINTING);
        check(port.sent.equals(Arrays.asList("chat:/seed", "action:START_SPRINTING")), "send order " + port.sent);

        final Object nativePacket = new Object();
        EventBus bus = new EventBus();
        final PacketEvent[] seen = new PacketEvent[1];
        bus.subscribe(PacketEvent.class, EventBus.HIGH, e -> {
            seen[0] = e;
            e.cancel();
        });
        PacketEvent out = bus.post(new PacketEvent(PacketEvent.Direction.OUTBOUND, nativePacket));
        check(seen[0] == out && out.isCancelled() && out.packet() == nativePacket && out.direction() == PacketEvent.Direction.OUTBOUND, "cancellable packet event");
        fails(() -> new PacketEvent(null, nativePacket), "direction required");
        fails(() -> new PacketEvent(PacketEvent.Direction.INBOUND, null), "packet required");
    }

    /**
     * Software render engine: the same contract as the version engines, on a pixel array. Fake 5 x 7 font where
     * each dot is decided by the character. antialias simulates an engine that blends the text edges with the background.
     */
    static class SoftwareRenderer implements Renderer2D, PixelGrid {
        final int scale;
        final int[] pixels;
        final int w;
        final int h;
        boolean antialias;
        boolean skipText;
        int rectRgb = RenderProbe.RECT_RGB;

        SoftwareRenderer(int scale, int guiW, int guiH) {
            this.scale = scale;
            this.w = guiW * scale;
            this.h = guiH * scale;
            this.pixels = new int[w * h];
            Arrays.fill(pixels, 0x202040);
        }

        private void block(int guiX, int guiY, int rgb) {
            for (int dy = 0; dy < scale; dy++) {
                for (int dx = 0; dx < scale; dx++) {
                    int x = guiX * scale + dx;
                    int y = guiY * scale + dy;
                    if (x >= 0 && y >= 0 && x < w && y < h) pixels[y * w + x] = rgb;
                }
            }
        }

        @Override
        public void fillRect(int x, int y, int width, int height, int argb) {
            int rgb = (argb & 0xFFFFFF) == RenderProbe.RECT_RGB ? rectRgb : argb & 0xFFFFFF;
            for (int j = 0; j < height; j++) {
                for (int i = 0; i < width; i++) block(x + i, y + j, rgb);
            }
        }

        @Override
        public void drawText(String text, int x, int y, int argb, boolean shadow) {
            if (skipText) return;
            for (int k = 0; k < text.length(); k++) {
                char c = text.charAt(k);
                for (int row = 0; row < 7; row++) {
                    for (int col = 0; col < 5; col++) {
                        if ((c * 31 + col * 7 + row * 13) % 3 == 0) block(x + k * 6 + col, y + row, argb & 0xFFFFFF);
                        else if (antialias && (c + col + row) % 5 == 0) block(x + k * 6 + col, y + row, 0x808080);
                    }
                }
            }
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
            return w / scale;
        }

        @Override
        public int guiHeight() {
            return h / scale;
        }

        @Override
        public int guiScale() {
            return scale;
        }

        @Override
        public int width() {
            return w;
        }

        @Override
        public int height() {
            return h;
        }

        @Override
        public int rgb(int x, int y) {
            return pixels[y * w + x];
        }
    }

    private static RenderProbe.Result probe(SoftwareRenderer renderer) {
        return RenderProbe.verify(RenderProbe.draw(renderer), renderer);
    }

    private static void render() {
        RenderProbe.Result at2 = probe(new SoftwareRenderer(2, 427, 240));
        check(at2.ok && at2.rectOk && at2.textPixels > 0 && at2.otherPixels == 0, "probe on a correct engine : " + at2.line());
        check(probe(new SoftwareRenderer(2, 427, 240)).textHash == at2.textHash, "same drawing, same fingerprint");
        RenderProbe.Result at3 = probe(new SoftwareRenderer(3, 284, 160));
        check(at3.ok && at3.textPixels == at2.textPixels * 9 / 4, "at scale 3: 9/4 of the scale 2 pixels");
        check(at3.textHash != at2.textHash, "the fingerprint depends on the scale");

        SoftwareRenderer wrongColor = new SoftwareRenderer(2, 427, 240);
        wrongColor.rectRgb = 0xFF0000;
        check(!probe(wrongColor).ok && !probe(wrongColor).rectOk, "wrong-color rectangle detected");
        SoftwareRenderer noText = new SoftwareRenderer(2, 427, 240);
        noText.skipText = true;
        check(!probe(noText).ok && probe(noText).textPixels == 0, "missing text detected");
        SoftwareRenderer blurred = new SoftwareRenderer(2, 427, 240);
        blurred.antialias = true;
        RenderProbe.Result soft = probe(blurred);
        check(!soft.ok && soft.otherPixels > 0 && soft.rectOk, "text edges blended with the background detected : " + soft.line());
        check(!probe(new SoftwareRenderer(2, 20, 20)).ok, "screen too small for the probe");
        fails(() -> RenderProbe.draw(new SoftwareRenderer(1, 100, 100) {
            @Override
            public int guiScale() {
                return 0;
            }
        }), "zero GUI scale rejected");
    }
}
