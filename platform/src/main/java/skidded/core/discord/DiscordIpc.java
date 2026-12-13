package skidded.core.discord;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.net.SocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import skidded.core.json.Json;

/**
 * Discord Rich Presence over the local IPC of the Discord desktop client, without a library: frames of
 * {@code [opcode int32 LE][length int32 LE][UTF-8 JSON]} on {@code \\.\pipe\discord-ipc-N} (Windows) or the
 * {@code discord-ipc-N} Unix socket (Linux, macOS; Java 16 or newer, reached by reflection since the core is Java 8).
 *
 * <p>One daemon thread owns the connection: it connects, sends the handshake, then sends the latest activity each time
 * it changes. When Discord is closed or restarted it retries every {@value #RETRY_MS} ms. Nothing here touches the game:
 * the module calls {@link #update} from the main thread and reads {@link #status()}.
 */
public final class DiscordIpc {
    public static final int OP_HANDSHAKE = 0;
    public static final int OP_FRAME = 1;
    public static final int OP_CLOSE = 2;
    public static final int OP_PING = 3;
    public static final int OP_PONG = 4;
    static final int RETRY_MS = 15000;
    /** Discord takes 5 activity updates per 20 s; closer ones are merged (the latest wins). */
    public static final int MIN_GAP_MS = 4000;
    /** Discord frames are small; anything larger is a broken or foreign pipe. */
    static final int MAX_FRAME = 64 * 1024;

    /** One connection to Discord. */
    public interface Pipe {
        InputStream in();

        OutputStream out();

        void close();
    }

    /** Opens a pipe to the running Discord client, or throws when there is none. */
    public interface Connector {
        Pipe connect() throws IOException;
    }

    public enum Status {
        STOPPED, CONNECTING, CONNECTED, NOT_RUNNING, REJECTED
    }

    private final String appId;
    private final Connector connector;
    private final Object lock = new Object();
    private Map<String, Object> wanted;   // guarded by lock; null clears the presence
    private boolean dirty;                // guarded by lock
    private volatile boolean running;
    private volatile boolean stopped;
    private volatile Status status = Status.STOPPED;
    private volatile String detail = "";

    public DiscordIpc(String appId, Connector connector) {
        if (!validAppId(appId)) throw new IllegalArgumentException("invalid Discord application id: " + appId);
        this.appId = appId;
        this.connector = connector;
    }

    /** A Discord application id is a snowflake: 17 to 20 digits. */
    public static boolean validAppId(String id) {
        if (id == null || id.length() < 17 || id.length() > 20) return false;
        for (int i = 0; i < id.length(); i++) {
            if (id.charAt(i) < '0' || id.charAt(i) > '9') return false;
        }
        return true;
    }

    public Status status() {
        return status;
    }

    /** Why the last connection attempt failed or ended, for the chat. */
    public String detail() {
        return detail;
    }

    public void start() {
        synchronized (lock) {
            if (running || stopped) return;
            running = true;
            dirty = true;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "Skidded-Discord");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Stops the thread without waiting for it (the game thread must not block on Discord): it clears the presence,
     * closes the pipe and ends by itself. A later {@link #start} on the same object is refused; make a new one.
     */
    public void stop() {
        synchronized (lock) {
            running = false;
            stopped = true;
            lock.notifyAll();
        }
        status = Status.STOPPED;
    }

    /** The activity to show (built by {@link #activity}); sent once the connection is up, only if it changed. */
    public void update(Map<String, Object> activity) {
        synchronized (lock) {
            if (activity == null ? wanted == null : activity.equals(wanted)) return;
            wanted = activity;
            dirty = true;
            lock.notifyAll();
        }
    }

    // --- connection thread

    private void loop() {
        while (running) {
            Pipe pipe = null;
            try {
                status = Status.CONNECTING;
                pipe = connector.connect();
                handshake(pipe);
                status = Status.CONNECTED;
                detail = "";
                synchronized (lock) {
                    dirty = true;
                }
                serve(pipe);
            } catch (RejectedException e) {
                status = Status.REJECTED;
                detail = e.getMessage();
            } catch (IOException e) {
                status = Status.NOT_RUNNING;
                detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } catch (RuntimeException e) {
                status = Status.NOT_RUNNING;
                detail = "unexpected reply: " + e.getMessage();
            } finally {
                if (pipe != null) {
                    if (!running) clearQuietly(pipe);
                    pipe.close();
                }
            }
            if (!running) break;
            synchronized (lock) {
                try {
                    if (running) lock.wait(RETRY_MS);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        if (stopped) status = Status.STOPPED;
    }

    private void handshake(Pipe pipe) throws IOException {
        Map<String, Object> hello = new LinkedHashMap<String, Object>();
        hello.put("v", 1);
        hello.put("client_id", appId);
        write(pipe.out(), OP_HANDSHAKE, Json.write(hello, false));
        Frame reply = read(pipe.in());
        if (reply.op == OP_CLOSE) throw new RejectedException(closeReason(reply.json));
        Object evt = Json.get(Json.parse(reply.json), "evt");
        if (!"READY".equals(evt)) throw new RejectedException("no READY from Discord: " + reply.json);
    }

    /** Sends each new activity, answers pings; returns when stopped, throws when Discord goes away. */
    private void serve(Pipe pipe) throws IOException {
        long lastSent = 0;
        while (true) {
            Map<String, Object> next;
            synchronized (lock) {
                while (true) {
                    if (!running) return;
                    long wait = dirty ? lastSent + MIN_GAP_MS - System.currentTimeMillis() : 0;   // 0: until notified
                    if (dirty && wait <= 0) break;
                    try {
                        lock.wait(wait);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                next = wanted;
                dirty = false;
            }
            lastSent = System.currentTimeMillis();
            write(pipe.out(), OP_FRAME, setActivity(next, nonce()));
            Frame reply = read(pipe.in());
            while (reply.op == OP_PING) {
                write(pipe.out(), OP_PONG, reply.json);
                reply = read(pipe.in());
            }
            if (reply.op == OP_CLOSE) throw new RejectedException(closeReason(reply.json));
            Object evt = Json.get(Json.parse(reply.json), "evt");
            if ("ERROR".equals(evt)) {
                detail = String.valueOf(Json.get(Json.get(Json.parse(reply.json), "data"), "message"));
            }
        }
    }

    private void clearQuietly(Pipe pipe) {
        try {
            write(pipe.out(), OP_FRAME, setActivity(null, nonce()));
            read(pipe.in());
        } catch (IOException | RuntimeException ignored) {
            // the presence goes away with the pipe anyway
        }
    }

    private static int counter;

    private static synchronized String nonce() {
        return "skidded-" + (++counter);
    }

    private static String closeReason(String json) {
        try {
            Object message = Json.get(Json.parse(json), "message");
            return message == null ? json : String.valueOf(message);
        } catch (IllegalArgumentException e) {
            return json;
        }
    }

    static final class RejectedException extends IOException {
        private static final long serialVersionUID = 1L;

        RejectedException(String message) {
            super(message);
        }
    }

    // --- protocol (static, checked without Discord)

    public static final class Frame {
        public final int op;
        public final String json;

        Frame(int op, String json) {
            this.op = op;
            this.json = json;
        }
    }

    public static void write(OutputStream out, int op, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        byte[] frame = new byte[8 + body.length];
        putIntLe(frame, 0, op);
        putIntLe(frame, 4, body.length);
        System.arraycopy(body, 0, frame, 8, body.length);
        out.write(frame);
        out.flush();
    }

    public static Frame read(InputStream in) throws IOException {
        byte[] head = readFully(in, 8);
        int op = getIntLe(head, 0);
        int length = getIntLe(head, 4);
        if (length < 0 || length > MAX_FRAME) throw new IOException("bad Discord frame length " + length);
        return new Frame(op, new String(readFully(in, length), StandardCharsets.UTF_8));
    }

    private static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException("Discord closed the connection");
            off += r;
        }
        return b;
    }

    private static void putIntLe(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >>> 8);
        b[at + 2] = (byte) (v >>> 16);
        b[at + 3] = (byte) (v >>> 24);
    }

    private static int getIntLe(byte[] b, int at) {
        return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8 | (b[at + 2] & 0xff) << 16 | (b[at + 3] & 0xff) << 24;
    }

    /** The SET_ACTIVITY command; a null activity clears the presence. */
    public static String setActivity(Map<String, Object> activity, String nonce) {
        Map<String, Object> args = new LinkedHashMap<String, Object>();
        args.put("pid", pid());
        args.put("activity", activity);
        Map<String, Object> cmd = new LinkedHashMap<String, Object>();
        cmd.put("cmd", "SET_ACTIVITY");
        cmd.put("args", args);
        cmd.put("nonce", nonce);
        return Json.write(cmd, false);
    }

    /**
     * An activity: two lines, the start time (Discord shows the elapsed time) and the large image. Discord refuses
     * texts shorter than 2 or longer than 128 characters, so they are padded or cut here.
     */
    public static Map<String, Object> activity(String details, String state, long startSeconds, String imageKey, String imageText) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("details", fit(details));
        a.put("state", fit(state));
        Map<String, Object> ts = new LinkedHashMap<String, Object>();
        ts.put("start", (double) startSeconds);
        a.put("timestamps", ts);
        Map<String, Object> assets = new LinkedHashMap<String, Object>();
        assets.put("large_image", imageKey);
        assets.put("large_text", fit(imageText));
        a.put("assets", assets);
        return a;
    }

    static String fit(String s) {
        if (s == null) s = "";
        if (s.length() > 128) s = s.substring(0, 125) + "...";
        while (s.length() < 2) s = s + " ";
        return s;
    }

    private static double pid() {
        String name = ManagementFactory.getRuntimeMXBean().getName();   // "1234@host" on every JVM in use
        int at = name.indexOf('@');
        try {
            return Long.parseLong(at > 0 ? name.substring(0, at) : name);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // --- real connector

    /** The Discord desktop client of this machine: first pipe or socket among discord-ipc-0 to 9 that opens. */
    public static Connector system() {
        return new Connector() {
            @Override
            public Pipe connect() throws IOException {
                boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
                IOException last = null;
                for (String path : candidates(windows)) {
                    try {
                        return windows ? windowsPipe(path) : unixSocket(path);
                    } catch (IOException e) {
                        last = e;
                    }
                }
                throw new IOException("Discord is not running" + (last instanceof UnsupportedJavaException ? " or " + last.getMessage() : ""));
            }
        };
    }

    static List<String> candidates(boolean windows) {
        List<String> paths = new ArrayList<String>();
        if (windows) {
            for (int i = 0; i < 10; i++) paths.add("\\\\.\\pipe\\discord-ipc-" + i);
            return paths;
        }
        List<String> dirs = new ArrayList<String>();
        for (String var : new String[] {"XDG_RUNTIME_DIR", "TMPDIR", "TMP", "TEMP"}) {
            String v = System.getenv(var);
            if (v != null && !v.isEmpty() && !dirs.contains(v)) dirs.add(v);
        }
        dirs.add("/tmp");
        for (String d : dirs) {
            for (String sub : new String[] {"", "app/com.discordapp.Discord/", "snap.discord/"}) {
                for (int i = 0; i < 10; i++) paths.add(d + File.separator + sub + "discord-ipc-" + i);
            }
        }
        return paths;
    }

    private static Pipe windowsPipe(String path) throws IOException {
        final RandomAccessFile file = new RandomAccessFile(path, "rw");
        final InputStream in = new InputStream() {
            @Override
            public int read() throws IOException {
                return file.read();
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                return file.read(b, off, len);
            }
        };
        final OutputStream out = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                file.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                file.write(b, off, len);
            }
        };
        return new Pipe() {
            @Override
            public InputStream in() {
                return in;
            }

            @Override
            public OutputStream out() {
                return out;
            }

            @Override
            public void close() {
                try {
                    file.close();
                } catch (IOException ignored) {
                    // nothing left to release
                }
            }
        };
    }

    static final class UnsupportedJavaException extends IOException {
        private static final long serialVersionUID = 1L;

        UnsupportedJavaException(String message) {
            super(message);
        }
    }

    /** Unix domain sockets exist in the JDK from Java 16: reached by reflection so the core still compiles for Java 8. */
    private static Pipe unixSocket(String path) throws IOException {
        if (!new File(path).exists()) throw new IOException("no socket at " + path);
        final SocketChannel channel;
        try {
            Class<?> addressType = Class.forName("java.net.UnixDomainSocketAddress");
            Object address = addressType.getMethod("of", String.class).invoke(null, path);
            Class<?> family = Class.forName("java.net.StandardProtocolFamily");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object unix = Enum.valueOf((Class) family, "UNIX");
            Method open = SocketChannel.class.getMethod("open", Class.forName("java.net.ProtocolFamily"));
            channel = (SocketChannel) open.invoke(null, unix);
            channel.connect((SocketAddress) address);
        } catch (ClassNotFoundException | NoSuchMethodException e) {
            throw new UnsupportedJavaException("Java " + System.getProperty("java.specification.version") + " has no Unix sockets (Java 16+ needed)");
        } catch (ReflectiveOperationException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw cause instanceof IOException ? (IOException) cause : new IOException(cause.toString());
        }
        final InputStream in = Channels.newInputStream(channel);
        final OutputStream out = Channels.newOutputStream(channel);
        return new Pipe() {
            @Override
            public InputStream in() {
                return in;
            }

            @Override
            public OutputStream out() {
                return out;
            }

            @Override
            public void close() {
                try {
                    channel.close();
                } catch (IOException ignored) {
                    // nothing left to release
                }
            }
        };
    }
}
