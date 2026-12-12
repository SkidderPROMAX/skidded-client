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
 * Auto-contrôle du coeur : exécuté par la tâche coreCheck de chaque version, sous le JDK du jeu (8, 17 ou 21), avec pour seul
 * classpath les classes du mod. Une condition fausse lève AssertionError : le code de sortie est alors non nul.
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
        check(Math.abs(expected - actual) < 1e-9, what + " : attendu " + expected + ", obtenu " + actual);
    }

    static void fails(Runnable action, String what) {
        checks++;
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " : aucune exception");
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
        System.out.println("[skidded-core] " + checks + " controles ok, java " + System.getProperty("java.specification.version"));
    }

    private static void identifiers() {
        Identifier ore = Identifier.parse("diamond_ore");
        check(ore.getNamespace().equals("minecraft") && ore.getPath().equals("diamond_ore"), "espace par defaut");
        check(ore.toString().equals("minecraft:diamond_ore"), "toString");
        check(Identifier.parse("skidded:module/aim").getPath().equals("module/aim"), "chemin avec barre");
        check(Identifier.of("skidded", "aim").equals(Identifier.parse("skidded:aim")), "of == parse");
        check(Identifier.of("skidded", "aim").hashCode() == Identifier.parse("skidded:aim").hashCode(), "hashCode");
        check(Identifier.parse("a:b").compareTo(Identifier.parse("a:c")) < 0, "ordre par chemin");
        check(Identifier.parse("a:z").compareTo(Identifier.parse("b:a")) < 0, "ordre par espace d'abord");
        for (String bad : new String[] {"", ":x", "x:", "Maj:x", "a:b:c", "a b", "a:B"}) {
            check(Identifier.tryParse(bad) == null, "tryParse refuse " + bad);
        }
        check(Identifier.tryParse(null) == null, "tryParse(null)");
        fails(() -> Identifier.parse("A"), "parse refuse une majuscule");
        fails(() -> Identifier.of("", "x"), "of refuse un espace vide");
    }

    private static void math() {
        near(-170, MathUtil.wrapDegrees(190), "wrap 190");
        near(170, MathUtil.wrapDegrees(-190), "wrap -190");
        near(-180, MathUtil.wrapDegrees(180), "wrap 180 : borne haute exclue");
        near(-180, MathUtil.wrapDegrees(540), "wrap 540");
        near(-1, MathUtil.wrapDegrees(359), "wrap 359");
        near(0, MathUtil.wrapDegrees(720), "wrap 720");
        check(MathUtil.floor(-0.5) == -1 && MathUtil.floor(1.9) == 1 && MathUtil.floor(-1.0) == -1 && MathUtil.floor(0.0) == 0, "floor");
        check(MathUtil.clamp(5, 0, 3) == 3 && MathUtil.clamp(-1, 0, 3) == 0 && MathUtil.clamp(2, 0, 3) == 2, "clamp entier");
        near(3, MathUtil.clamp(9.0, 0, 3), "clamp decimal haut");
        near(1.5, MathUtil.clamp(1.5, 0, 3), "clamp decimal dedans");
        near(5, MathUtil.lerp(0, 10, 0.5), "lerp");

        Vec3 a = new Vec3(1, 2, 3);
        Vec3 b = new Vec3(4, 5, 6);
        check(a.add(b).equals(new Vec3(5, 7, 9)), "add");
        check(a.add(1, 1, 1).equals(new Vec3(2, 3, 4)), "add composantes");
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
        check(Vec3.ZERO.normalize().equals(Vec3.ZERO), "normalize du vecteur nul");
        check(a.lerp(b, 0.5).equals(new Vec3(2.5, 3.5, 4.5)), "lerp vecteur");
        check(a.hashCode() == new Vec3(1, 2, 3).hashCode() && !a.equals(b), "equals, hashCode");

        BlockPos p = BlockPos.containing(new Vec3(-0.5, 64.2, 1.9));
        check(p.equals(new BlockPos(-1, 64, 1)), "containing arrondit par le bas");
        check(p.offset(1, 1, 1).equals(new BlockPos(0, 65, 2)), "offset");
        check(new BlockPos(0, 0, 0).center().equals(new Vec3(0.5, 0.5, 0.5)), "center");
        near(25, new BlockPos(0, 0, 0).distanceSquared(new BlockPos(3, 4, 0)), "distanceSquared");
        check(new BlockPos(Integer.MIN_VALUE, 0, 0).distanceSquared(new BlockPos(Integer.MAX_VALUE, 0, 0)) > 1.8e19, "distanceSquared sans debordement");
        check(new BlockPos(-1, 0, -17).chunkX() == -1 && new BlockPos(-1, 0, -17).chunkZ() == -2, "chunk negatif");
        check(new BlockPos(16, 0, 15).chunkX() == 1 && new BlockPos(16, 0, 15).chunkZ() == 0, "chunk positif");
        check(new BlockPos(1, 2, 3).hashCode() == new BlockPos(1, 2, 3).hashCode() && !new BlockPos(1, 2, 3).equals(new BlockPos(3, 2, 1)), "BlockPos equals, hashCode");

        Rotation r = Rotation.of(190, 100);
        near(-170, r.yaw, "yaw normalise");
        near(90, r.pitch, "pitch borne");
        direction(0, 0, 0, 0, 1, "sud");
        direction(90, 0, -1, 0, 0, "ouest");
        direction(-90, 0, 1, 0, 0, "est");
        direction(0, -90, 0, 1, 0, "haut");
        direction(0, 90, 0, -1, 0, "bas");
        for (double yaw : new double[] {-179, -90, -45, 0, 30, 90, 179}) {
            for (double pitch : new double[] {-80, -30, 0, 45, 89}) {
                Rotation back = Rotation.fromDirection(Rotation.of(yaw, pitch).toDirection());
                near(yaw, back.yaw, "aller-retour yaw " + yaw + "/" + pitch);
                near(pitch, back.pitch, "aller-retour pitch " + yaw + "/" + pitch);
            }
        }
        check(Rotation.fromDirection(Vec3.ZERO).equals(Rotation.of(0, 0)), "direction nulle");
        near(20, Rotation.of(170, 0).yawDeltaTo(Rotation.of(-170, 0)), "ecart de yaw par le plus court");
        near(-20, Rotation.of(-170, 0).yawDeltaTo(Rotation.of(170, 0)), "ecart de yaw inverse");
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
        check(base.plain().equals("a"), "append ne modifie pas l'original");
        check(Text.colored("Red", LegacyColor.RED.rgb).toLegacy().equals("\u00A7cRed"), "toLegacy d'une couleur");

        Text t = Text.parseLegacy("\u00A7cRed\u00A7r plain \u00A7l\u00A7nBold");
        check(t.plain().equals("Red plain Bold"), "plain apres parse");
        check(t.spans().size() == 3, "trois morceaux");
        check(t.spans().get(0).style.rgb == LegacyColor.RED.rgb, "rouge");
        check(t.spans().get(1).style.equals(Style.NONE), "r remet a zero");
        check(t.spans().get(2).style.bold && t.spans().get(2).style.underline && !t.spans().get(2).style.hasColor(), "attributs cumules");
        check(Text.parseLegacy(t.toLegacy()).equals(t), "aller-retour parse puis toLegacy");
        check(Text.stripLegacy("\u00A7cHello \u00A7lWorld\u00A7r!").equals("Hello World!"), "stripLegacy");
        check(Text.parseLegacy("\u00A7cRed\u00A7lBold").spans().get(1).style.rgb == LegacyColor.RED.rgb, "un attribut garde la couleur");
        check(!Text.parseLegacy("\u00A7lBold\u00A7cRed").spans().get(1).style.bold, "une couleur remet les attributs a zero");
        check(Text.parseLegacy("a\u00A7zb").plain().equals("ab"), "code inconnu ignore");
        check(Text.parseLegacy("fin\u00A7").plain().equals("fin\u00A7"), "section final conserve");
        check(LegacyColor.nearest(0xFE5454) == LegacyColor.RED && LegacyColor.nearest(0x000001) == LegacyColor.BLACK, "couleur la plus proche");
        check(LegacyColor.byCode('A') == LegacyColor.GREEN && LegacyColor.byCode('z') == null, "byCode");
        check(Text.colored("x", 0xFF0000).toLegacy().equals("\u00A74x"), "RVB hors palette : le plus proche");
        check(Text.literal("a").append("b").append(Text.colored("c", 0x55FF55)).toLegacy().equals("ab\u00A7ac"), "append puis toLegacy");
        check(Text.colored("x", 0x55FF55).append("y").toLegacy().equals("\u00A7ax\u00A7ry"), "retour a zero apres un morceau stylé");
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
        check(bus.post(ping) == ping, "post rend l'evenement");
        check(order.toString().equals("Hh12l"), "ordre : priorite decroissante, puis abonnement (" + order + ")");

        order.setLength(0);
        bus.post(new SubPing());
        bus.post(new Pong());
        check(order.length() == 0, "classe exacte : ni sous-classe ni autre classe");

        final int[] count = new int[1];
        EventBus.Subscription once = bus.subscribe(Pong.class, e -> count[0]++);
        bus.subscribe(Pong.class, e -> count[0] += 10);
        bus.post(new Pong());
        once.cancel();
        once.cancel();
        bus.post(new Pong());
        check(count[0] == 1 + 10 + 10, "desabonnement, et sans effet la seconde fois (" + count[0] + ")");

        EventBus second = new EventBus();
        final boolean[] sawCancelled = new boolean[1];
        second.subscribe(Ping.class, EventBus.HIGH, e -> e.cancel());
        second.subscribe(Ping.class, e -> sawCancelled[0] = e.isCancelled());
        check(second.post(new Ping()).isCancelled() && sawCancelled[0], "annulation visible des suivants et de l'emetteur");

        EventBus failing = new EventBus();
        final Object[] reported = new Object[2];
        failing.setErrorHandler((event, error) -> {
            reported[0] = event;
            reported[1] = error;
        });
        final boolean[] after = new boolean[1];
        failing.subscribe(Pong.class, EventBus.HIGH, e -> {
            throw new IllegalStateException("sonde");
        });
        failing.subscribe(Pong.class, e -> after[0] = true);
        Pong pong = new Pong();
        failing.post(pong);
        check(after[0] && reported[0] == pong && reported[1] instanceof IllegalStateException, "une exception n'arrete pas les suivants");

        final EventBus growing = new EventBus();
        final int[] calls = new int[2];
        growing.subscribe(Pong.class, e -> {
            calls[0]++;
            if (calls[0] == 1) growing.subscribe(Pong.class, x -> calls[1]++);
        });
        growing.post(new Pong());
        check(calls[0] == 1 && calls[1] == 0, "abonnement pendant une emission : pas dans l'emission en cours");
        growing.post(new Pong());
        check(calls[0] == 2 && calls[1] == 1, "abonnement pendant une emission : dans la suivante");

        EventBus twice = new EventBus();
        final int[] n = new int[1];
        EventBus.Listener<Pong> same = e -> n[0]++;
        EventBus.Subscription first = twice.subscribe(Pong.class, same);
        twice.subscribe(Pong.class, same);
        twice.post(new Pong());
        first.cancel();
        twice.post(new Pong());
        check(n[0] == 3, "le meme ecouteur abonne deux fois : un desabonnement n'en retire qu'un (" + n[0] + ")");
        check(new EventBus().post(new Pong()) != null, "emission sans ecouteur");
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
        check(scheduler.pending() == 3 && log.length() == 0, "rien avant le premier tick");
        ticks(scheduler, 1);
        check(log.toString().equals("ab"), "0 vaut 1, ordre d'enregistrement (" + log + ")");
        ticks(scheduler, 1);
        check(log.toString().equals("ab"), "pas avant l'echeance");
        ticks(scheduler, 1);
        check(log.toString().equals("abc") && scheduler.pending() == 0, "au troisieme tick (" + log + ")");

        final Scheduler repeating = new Scheduler();
        final int[] runs = new int[1];
        final Scheduler.Task every = repeating.runEvery(2, 3, () -> runs[0]++);
        ticks(repeating, 1);
        check(runs[0] == 0, "repetee : pas avant le delai");
        ticks(repeating, 1);
        check(runs[0] == 1, "repetee : premiere execution au tick 2");
        ticks(repeating, 2);
        check(runs[0] == 1, "repetee : periode de 3");
        ticks(repeating, 1);
        check(runs[0] == 2, "repetee : deuxieme execution au tick 5");
        ticks(repeating, 3);
        check(runs[0] == 3, "repetee : troisieme execution au tick 8");
        every.cancel();
        ticks(repeating, 6);
        check(runs[0] == 3 && every.isCancelled(), "repetee annulee");

        final Scheduler cancelling = new Scheduler();
        final boolean[] ran = new boolean[1];
        cancelling.runLater(1, () -> ran[0] = true).cancel();
        ticks(cancelling, 2);
        check(!ran[0] && cancelling.pending() == 0, "annulee avant l'echeance");

        final Scheduler nested = new Scheduler();
        final int[] depth = new int[1];
        nested.runLater(1, () -> {
            depth[0]++;
            nested.runLater(0, () -> depth[0] += 10);
        });
        ticks(nested, 1);
        check(depth[0] == 1, "une tache demandee pendant tick() ne tourne pas dans ce tick");
        ticks(nested, 1);
        check(depth[0] == 11, "elle tourne au tick suivant");

        final Scheduler failing = new Scheduler();
        final Throwable[] error = new Throwable[1];
        failing.setErrorHandler(e -> error[0] = e);
        final int[] after = new int[1];
        final int[] throwing = new int[1];
        failing.runEvery(1, 1, () -> {
            throwing[0]++;
            throw new IllegalStateException("sonde");
        });
        failing.runLater(1, () -> after[0]++);
        ticks(failing, 3);
        check(error[0] instanceof IllegalStateException && throwing[0] == 1 && after[0] == 1, "exception : annulee, les autres continuent");

        final Scheduler self = new Scheduler();
        final int[] selfRuns = new int[1];
        final Scheduler.Task[] holder = new Scheduler.Task[1];
        holder[0] = self.runEvery(1, 1, () -> {
            if (++selfRuns[0] == 2) holder[0].cancel();
        });
        ticks(self, 5);
        check(selfRuns[0] == 2, "une tache repetee peut s'annuler elle-meme");

        final Scheduler hop = new Scheduler();
        final Thread[] ranOn = new Thread[1];
        Thread other = new Thread(() -> hop.runLater(0, () -> ranOn[0] = Thread.currentThread()));
        other.start();
        try {
            other.join();
        } catch (InterruptedException e) {
            throw new AssertionError("interrompu");
        }
        check(ranOn[0] == null, "demandee depuis un autre fil : pas executee tout de suite");
        hop.tick();
        check(ranOn[0] == Thread.currentThread(), "demandee depuis un autre fil : executee dans tick()");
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
        check(flag.get() && cps.get() == 8 && reach.get() == 3.0 && prefix.get().equals("[s]") && mode.get() == Mode.SMOOTH, "valeurs par defaut");
        check(flag.isDefault(), "isDefault");
        cps.set(99);
        reach.set(10.0);
        check(cps.get() == 20 && reach.get() == 6.0, "borne haute");
        cps.set(-5);
        reach.set(0.5);
        check(cps.get() == 1 && reach.get() == 3.0, "borne basse");
        check(Setting.integer("x", 50, 1, 20).get() == 20, "defaut ramene dans les bornes");
        cps.reset();
        check(cps.get() == 8 && cps.isDefault(), "reset");
        fails(() -> Setting.bool("Cle Invalide", true), "cle invalide");
        fails(() -> prefix.set(null), "valeur nulle");
        fails(() -> Setting.integer("k", 0, 5, 1), "bornes inversees");

        Config config = new Config();
        config.register(flag);
        config.register(cps);
        config.register(reach);
        config.register(prefix);
        config.register(mode);
        fails(() -> config.register(Setting.bool("aim.enabled", false)), "cle enregistree deux fois");
        check(config.find("aim.mode") == mode && config.find("absent") == null && config.all().size() == 5, "find, all");

        Path dir = Files.createTempDirectory("skidded-core");
        try {
            Path file = dir.resolve("sous-dossier").resolve("config.txt");
            check(config.load(file).isEmpty(), "fichier absent : aucun probleme");
            flag.set(false);
            cps.set(12);
            reach.set(4.5);
            prefix.set("a=b\\c\nd\r e");
            mode.set(Mode.SNAP);
            config.save(file);
            check(!Files.exists(dir.resolve("sous-dossier").resolve("config.txt.tmp")), "pas de fichier temporaire");
            byte[] first = Files.readAllBytes(file);
            config.save(file);
            check(Arrays.equals(first, Files.readAllBytes(file)), "ecriture deterministe");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            check(lines.size() == 6 && lines.get(1).startsWith("aim.enabled=") && lines.get(2).startsWith("aim.mode=")
                    && lines.get(3).startsWith("chat.prefix=") && lines.get(5).startsWith("reach.range="), "une ligne par cle, triee");

            Config fresh = new Config();
            Setting<Boolean> flag2 = fresh.register(Setting.bool("aim.enabled", true));
            Setting<Integer> cps2 = fresh.register(Setting.integer("clicker.cps", 8, 1, 20));
            Setting<Double> reach2 = fresh.register(Setting.decimal("reach.range", 3.0, 3.0, 6.0));
            Setting<String> prefix2 = fresh.register(Setting.string("chat.prefix", "[s]"));
            Setting<Mode> mode2 = fresh.register(Setting.choice("aim.mode", Mode.SMOOTH));
            check(fresh.load(file).isEmpty(), "relecture sans probleme");
            check(!flag2.get() && cps2.get() == 12 && reach2.get() == 4.5 && mode2.get() == Mode.SNAP, "valeurs relues");
            check(prefix2.get().equals("a=b\\c\nd\r e"), "valeur avec = \\ et fins de ligne relue");

            Config partial = new Config();
            partial.register(Setting.bool("aim.enabled", true));
            partial.load(file);
            Path other = dir.resolve("autre.txt");
            partial.save(other);
            check(Files.readAllLines(other, StandardCharsets.UTF_8).size() == 6, "les cles non reclamees sont gardees a l'ecriture");
            Config later = new Config();
            later.load(other);
            Setting<Integer> cps3 = later.register(Setting.integer("clicker.cps", 8, 1, 20));
            check(cps3.get() == 12, "reglage enregistre apres load : valeur appliquee");

            Files.write(dir.resolve("abime.txt"), Arrays.asList("garbage", "# commentaire", "", "clicker.cps=abc", "aim.enabled=maybe",
                    "reach.range=99", "aim.mode=\u00C9norme", "chat.prefix=ok\r"), StandardCharsets.UTF_8);
            Config damaged = new Config();
            Setting<Integer> cps4 = damaged.register(Setting.integer("clicker.cps", 8, 1, 20));
            Setting<Boolean> flag4 = damaged.register(Setting.bool("aim.enabled", true));
            Setting<Double> reach4 = damaged.register(Setting.decimal("reach.range", 3.0, 3.0, 6.0));
            Setting<Mode> mode4 = damaged.register(Setting.choice("aim.mode", Mode.SMOOTH));
            List<String> problems = damaged.load(dir.resolve("abime.txt"));
            check(problems.size() == 4, "quatre problemes signales : " + problems);
            check(cps4.get() == 8 && flag4.get() && mode4.get() == Mode.SMOOTH, "valeur invalide : defaut garde");
            check(reach4.get() == 6.0, "hors bornes : ramenee a la borne, sans probleme signale");
        } finally {
            delete(dir);
        }
    }

    /** Hôte factice : enregistre ce que le coeur envoie, comme le fera l'hôte de chaque version avec les paquets natifs. */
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
            if (!connected) throw new IllegalStateException("hors partie");
        }
    }

    private static void packets() {
        check(PlayerAction.values().length == 4 && PlayerAction.valueOf("STOP_SNEAKING") == PlayerAction.STOP_SNEAKING, "actions de joueur");
        RecordingPort port = new RecordingPort();
        check(!port.isConnected(), "hors partie");
        try {
            port.sendChat("x");
            throw new AssertionError("sendChat hors partie sans exception");
        } catch (IllegalStateException expected) {
            checks++;
        }
        port.connected = true;
        port.sendChat("/seed");
        port.sendAction(PlayerAction.START_SPRINTING);
        check(port.sent.equals(Arrays.asList("chat:/seed", "action:START_SPRINTING")), "ordre d'envoi " + port.sent);

        final Object nativePacket = new Object();
        EventBus bus = new EventBus();
        final PacketEvent[] seen = new PacketEvent[1];
        bus.subscribe(PacketEvent.class, EventBus.HIGH, e -> {
            seen[0] = e;
            e.cancel();
        });
        PacketEvent out = bus.post(new PacketEvent(PacketEvent.Direction.OUTBOUND, nativePacket));
        check(seen[0] == out && out.isCancelled() && out.packet() == nativePacket && out.direction() == PacketEvent.Direction.OUTBOUND, "evenement de paquet annulable");
        fails(() -> new PacketEvent(null, nativePacket), "direction requise");
        fails(() -> new PacketEvent(PacketEvent.Direction.INBOUND, null), "paquet requis");
    }

    /**
     * Moteur de rendu logiciel : le même contrat que les moteurs de version, sur un tableau de pixels. Police factice 5 x 7 dont
     * chaque point est décidé par le caractère. antialias simule un moteur qui mélange les bords du texte avec le fond.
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
        check(at2.ok && at2.rectOk && at2.textPixels > 0 && at2.otherPixels == 0, "sonde sur un moteur correct : " + at2.line());
        check(probe(new SoftwareRenderer(2, 427, 240)).textHash == at2.textHash, "meme dessin, meme empreinte");
        RenderProbe.Result at3 = probe(new SoftwareRenderer(3, 284, 160));
        check(at3.ok && at3.textPixels == at2.textPixels * 9 / 4, "a l'echelle 3 : 9/4 des pixels de l'echelle 2");
        check(at3.textHash != at2.textHash, "l'empreinte depend de l'echelle");

        SoftwareRenderer wrongColor = new SoftwareRenderer(2, 427, 240);
        wrongColor.rectRgb = 0xFF0000;
        check(!probe(wrongColor).ok && !probe(wrongColor).rectOk, "rectangle de la mauvaise couleur detecte");
        SoftwareRenderer noText = new SoftwareRenderer(2, 427, 240);
        noText.skipText = true;
        check(!probe(noText).ok && probe(noText).textPixels == 0, "texte absent detecte");
        SoftwareRenderer blurred = new SoftwareRenderer(2, 427, 240);
        blurred.antialias = true;
        RenderProbe.Result soft = probe(blurred);
        check(!soft.ok && soft.otherPixels > 0 && soft.rectOk, "bords du texte melanges au fond detectes : " + soft.line());
        check(!probe(new SoftwareRenderer(2, 20, 20)).ok, "ecran trop petit pour la sonde");
        fails(() -> RenderProbe.draw(new SoftwareRenderer(1, 100, 100) {
            @Override
            public int guiScale() {
                return 0;
            }
        }), "echelle GUI nulle refusee");
    }
}
