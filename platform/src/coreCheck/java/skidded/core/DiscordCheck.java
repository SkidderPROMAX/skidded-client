package skidded.core;

import static skidded.core.CoreCheck.check;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import skidded.core.config.Setting;
import skidded.core.discord.DiscordIpc;
import skidded.core.json.Json;
import skidded.core.module.Dimension;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Modules;
import skidded.core.module.misc.DiscordPresence;

/** Discord Rich Presence: the IPC frames, the commands, and the module against a fake Discord on a loopback socket. */
final class DiscordCheck {
    private static final String ID = "123456789012345678";

    private DiscordCheck() {
    }

    static void run() throws IOException {
        frames();
        commands();
        try {
            session();
            rejected();
            absent();
        } catch (InterruptedException e) {
            throw new AssertionError("interrupted", e);
        }
        registry();
    }

    private static void frames() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DiscordIpc.write(out, DiscordIpc.OP_FRAME, "{\"a\":\"é\"}");
        byte[] b = out.toByteArray();
        check(b.length == 8 + 10 && b[0] == 1 && b[1] == 0 && b[4] == 10 && b[5] == 0, "frame header: opcode then UTF-8 length, little endian");
        DiscordIpc.Frame f = DiscordIpc.read(new ByteArrayInputStream(b));
        check(f.op == DiscordIpc.OP_FRAME && f.json.equals("{\"a\":\"é\"}"), "frame round trip");
        byte[] huge = {1, 0, 0, 0, 0, 0, 1, 0};   // 65536 bytes announced
        check(throwsIo(huge), "a frame over 64 KiB is refused");
        byte[] cut = {1, 0, 0, 0, 5, 0, 0, 0, '{'};
        check(throwsIo(cut), "a truncated frame is an IOException, not a hang");
    }

    private static boolean throwsIo(byte[] b) {
        try {
            DiscordIpc.read(new ByteArrayInputStream(b));
            return false;
        } catch (IOException expected) {
            return true;
        }
    }

    private static void commands() {
        check(DiscordIpc.validAppId(ID) && !DiscordIpc.validAppId("") && !DiscordIpc.validAppId(null) && !DiscordIpc.validAppId("12345")
                && !DiscordIpc.validAppId("12345678901234567a") && !DiscordIpc.validAppId("123456789012345678901"), "application id: 17 to 20 digits");
        Map<String, Object> a = DiscordIpc.activity("Minecraft 1.8.9", "", 1700000000L, "skidded", "Skidded Client");
        check(a.get("state").equals("  ") && a.get("details").equals("Minecraft 1.8.9"), "texts under 2 characters are padded (Discord refuses them)");
        String longText = new String(new char[200]).replace('\0', 'x');
        check(((String) DiscordIpc.activity(longText, "ok", 0, "k", "t").get("details")).length() == 128, "texts over 128 characters are cut");
        Object cmd = Json.parse(DiscordIpc.setActivity(a, "n1"));
        check("SET_ACTIVITY".equals(Json.get(cmd, "cmd")) && "n1".equals(Json.get(cmd, "nonce")), "SET_ACTIVITY with its nonce");
        check(Json.num(Json.get(Json.get(cmd, "args"), "pid"), 0) > 0, "the pid of this JVM is sent");
        check(Json.num(Json.get(Json.get(Json.get(Json.get(cmd, "args"), "activity"), "timestamps"), "start"), 0) == 1700000000d, "start time in seconds");
        Object clear = Json.parse(DiscordIpc.setActivity(null, "n2"));
        Map<String, Object> args = Json.obj(Json.get(clear, "args"));
        check(args.containsKey("activity") && args.get("activity") == null, "a null activity clears the presence");
        check(DiscordIpc.Status.values().length == 5, "five states");
    }

    // --- a fake Discord: one connection at a time on a loopback port

    private static final class FakeDiscord implements DiscordIpc.Connector {
        final ServerSocket server;
        final List<DiscordIpc.Frame> received = Collections.synchronizedList(new ArrayList<DiscordIpc.Frame>());
        final String reject;
        volatile boolean closed;

        FakeDiscord(String reject) throws IOException {
            this.server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
            this.reject = reject;
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    serve();
                }
            }, "fake-discord");
            t.setDaemon(true);
            t.start();
        }

        private void serve() {
            while (true) {
                try (Socket s = server.accept()) {
                    closed = false;
                    session(s.getInputStream(), s.getOutputStream());
                } catch (IOException e) {
                    // the client closed: wait for the next one
                }
                closed = true;
            }
        }

        private void session(InputStream in, OutputStream out) throws IOException {
            DiscordIpc.Frame hello = DiscordIpc.read(in);
            received.add(hello);
            if (reject != null) {
                DiscordIpc.write(out, DiscordIpc.OP_CLOSE, "{\"code\":4000,\"message\":\"" + reject + "\"}");
                return;
            }
            DiscordIpc.write(out, DiscordIpc.OP_FRAME, "{\"cmd\":\"DISPATCH\",\"evt\":\"READY\",\"data\":{\"v\":1}}");
            DiscordIpc.write(out, DiscordIpc.OP_PING, "{\"p\":1}");   // a ping before the first reply: it must be answered
            while (true) {
                DiscordIpc.Frame f = DiscordIpc.read(in);
                received.add(f);
                if (f.op == DiscordIpc.OP_FRAME) DiscordIpc.write(out, DiscordIpc.OP_FRAME, "{\"cmd\":\"SET_ACTIVITY\",\"evt\":null}");
            }
        }

        @Override
        public DiscordIpc.Pipe connect() throws IOException {
            final Socket s = new Socket(InetAddress.getLoopbackAddress(), server.getLocalPort());
            return new DiscordIpc.Pipe() {
                @Override
                public InputStream in() {
                    try {
                        return s.getInputStream();
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }

                @Override
                public OutputStream out() {
                    try {
                        return s.getOutputStream();
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }

                @Override
                public void close() {
                    try {
                        s.close();
                    } catch (IOException ignored) {
                        // test socket
                    }
                }
            };
        }

        /** The SET_ACTIVITY frames received so far. */
        List<Object> activities() {
            List<Object> list = new ArrayList<Object>();
            synchronized (received) {
                for (DiscordIpc.Frame f : received) {
                    if (f.op == DiscordIpc.OP_FRAME) list.add(Json.get(Json.get(Json.parse(f.json), "args"), "activity"));
                }
            }
            return list;
        }

        boolean ponged() {
            synchronized (received) {
                for (DiscordIpc.Frame f : received) {
                    if (f.op == DiscordIpc.OP_PONG && f.json.equals("{\"p\":1}")) return true;
                }
            }
            return false;
        }
    }

    /** Ticks the manager until the condition holds, at most 5 s: the IPC runs on its own thread. */
    private interface Condition {
        boolean holds();
    }

    private static boolean await(ModuleManager m, Condition c) throws InterruptedException {
        for (int i = 0; i < 250; i++) {
            if (m != null) m.tick();
            if (c.holds()) return true;
            Thread.sleep(20);
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static ModuleManager manager(FakeHost host, DiscordPresence module, String id) {
        ModuleManager m = ModuleCheck.manager(host);
        m.register(module);
        if (id != null) ((Setting<String>) m.config().find("discordpresence.app_id")).set(id);
        return m;
    }

    private static void session() throws IOException, InterruptedException {
        final FakeDiscord discord = new FakeDiscord(null);
        FakeHost host = new FakeHost("1.16.5");
        host.inWorld = false;
        ModuleManager empty = manager(host, new DiscordPresence(discord), null);
        String refusal = empty.enable("DiscordPresence");
        check(DiscordPresence.APP_ID.isEmpty() ? refusal != null && refusal.contains("app_id") : refusal == null, "an empty application id is refused with its name");
        empty.disable("DiscordPresence");

        final FakeHost h = new FakeHost("1.16.5");
        h.inWorld = false;
        final ModuleManager m = manager(h, new DiscordPresence(discord), ID);
        check(m.enable("DiscordPresence") == null, "enables with an application id");
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                return !discord.activities().isEmpty();
            }
        }), "the first activity reaches Discord");
        DiscordIpc.Frame hello = null;
        synchronized (discord.received) {
            for (DiscordIpc.Frame f : discord.received) {
                if (f.op == DiscordIpc.OP_HANDSHAKE) hello = f;
            }
        }
        check(hello != null && ID.equals(Json.get(Json.parse(hello.json), "client_id")) && Json.num(Json.get(Json.parse(hello.json), "v"), 0) == 1,
                "handshake: version 1 and the application id");
        Object first = discord.activities().get(0);
        check("Minecraft 1.16.5".equals(Json.get(first, "details")) && "In the menus".equals(Json.get(first, "state")), "menus: version and place");
        check("skidded".equals(Json.get(Json.get(first, "assets"), "large_image")) && "Skidded Client".equals(Json.get(Json.get(first, "assets"), "large_text")), "logo and its text");
        Object button = Json.arr(Json.get(first, "buttons")).isEmpty() ? null : Json.arr(Json.get(first, "buttons")).get(0);
        check(Json.arr(Json.get(first, "buttons")).size() == 1 && "Download Skidded Client".equals(Json.get(button, "label"))
                && DiscordPresence.DOWNLOAD_URL.equals(Json.get(button, "url")) && ((String) Json.get(button, "label")).length() <= 32,
                "one download button, label within Discord's 32 characters");
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                return h.printed.contains("[discord] status active");
            }
        }), "the chat says when the presence is active: " + h.printed);
        check(discord.ponged(), "pings are answered with the same payload");

        h.inWorld = true;
        h.player = SpeedrunCheck.view(0, 64, 0, 0, 0, skidded.core.math.Vec3.ZERO, true, 20, Dimension.NETHER);
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                List<Object> a = discord.activities();
                return "In the Nether".equals(Json.get(a.get(a.size() - 1), "state"));
            }
        }), "entering the Nether updates the presence");
        m.register(new ModuleCheck.Everywhere());
        m.enable("Everywhere");
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                List<Object> a = discord.activities();
                return "In the Nether - 1 module on".equals(Json.get(a.get(a.size() - 1), "state"));
            }
        }), "the presence counts the running modules, itself left out");
        m.disable("Everywhere");
        int before = discord.activities().size();
        h.player = SpeedrunCheck.view(0, 64, 0, 0, 0, skidded.core.math.Vec3.ZERO, true, 20, Dimension.END);
        m.tick();
        h.player = SpeedrunCheck.view(0, 64, 0, 0, 0, skidded.core.math.Vec3.ZERO, true, 20, Dimension.OVERWORLD);
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                List<Object> a = discord.activities();
                return "In the Overworld".equals(Json.get(a.get(a.size() - 1), "state"));
            }
        }) && discord.activities().size() - before <= 2, "updates closer than " + DiscordIpc.MIN_GAP_MS + " ms are merged, the latest wins");
        int sent = discord.activities().size();
        for (int i = 0; i < 40; i++) m.tick();
        Thread.sleep(100);
        check(discord.activities().size() == sent, "an unchanged activity is not sent again");

        m.disable("DiscordPresence");
        check(await(null, new Condition() {
            @Override
            public boolean holds() {
                List<Object> a = discord.activities();
                return a.get(a.size() - 1) == null && discord.closed;
            }
        }), "disabling clears the presence and closes the pipe");
    }

    private static void rejected() throws IOException, InterruptedException {
        FakeDiscord discord = new FakeDiscord("Invalid Client ID");
        final FakeHost h = new FakeHost("1.8.9");
        ModuleManager m = manager(h, new DiscordPresence(discord), ID);
        check(m.enable("DiscordPresence") == null, "enables before Discord answers");
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                return h.printed.contains("[discord] refused by Discord: Invalid Client ID");
            }
        }), "a refusal from Discord is told once with its reason: " + h.printed);
        m.disable("DiscordPresence");
    }

    private static void absent() throws InterruptedException {
        final FakeHost h = new FakeHost("1.20.4");
        ModuleManager m = manager(h, new DiscordPresence(new DiscordIpc.Connector() {
            @Override
            public DiscordIpc.Pipe connect() throws IOException {
                throw new IOException("Discord is not running");
            }
        }), ID);
        check(m.enable("DiscordPresence") == null, "enables without Discord");
        check(await(m, new Condition() {
            @Override
            public boolean holds() {
                return h.printed.size() == 1 && h.printed.get(0).startsWith("[discord] Discord not found");
            }
        }), "no Discord: one line, not one per tick: " + h.printed);
        for (int i = 0; i < 100; i++) m.tick();
        check(h.printed.size() == 1, "still one line");
        m.disable("DiscordPresence");
        check(m.find("DiscordPresence") != null && !m.find("DiscordPresence").isEnabled(), "disabled");
    }

    private static void registry() {
        boolean listed = false;
        for (Module x : Modules.create()) listed |= x instanceof DiscordPresence;
        check(listed, "DiscordPresence is in the module list");
        check(!DiscordIpc.validAppId(DiscordPresence.APP_ID) == DiscordPresence.APP_ID.isEmpty(), "APP_ID is empty or a valid id");
        // Without a data folder (smoke, tests) the real module stays inert: enabling it neither fails nor reaches Discord.
        FakeHost host = new FakeHost("1.21.11");
        ModuleManager m = ModuleCheck.manager(host);
        m.register(new DiscordPresence());
        check(m.enable("DiscordPresence") == null && host.printed.isEmpty(), "inert without a data folder");
        for (int i = 0; i < 5; i++) m.tick();
        m.disable("DiscordPresence");
        check(host.printed.isEmpty(), "still silent");
    }
}
