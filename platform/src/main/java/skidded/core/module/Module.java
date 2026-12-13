package skidded.core.module;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import skidded.core.config.Setting;
import skidded.core.event.EventBus;
import skidded.core.net.PacketEvent;
import skidded.core.render.Renderer2D;
import skidded.core.render.Renderer3D;
import skidded.core.schedule.Scheduler;

/**
 * A module: a client behavior, written once in the core (strict Java 8, no Minecraft type) and wired to the game by
 * each version's host. It declares its version range through {@link Supported} (mandatory) and the capabilities it needs
 * through the constructor; the {@link ModuleManager} only enables it within its range and on a host that provides those capabilities.
 * The methods onEnable, onDisable, tick, packet, render2D and render3D are called by the manager only, on the main thread.
 */
public abstract class Module {
    private final Category category;
    private final String description;
    private final Set<Capability> requires;
    private final List<EventBus.Subscription> subscriptions = new ArrayList<EventBus.Subscription>();
    private final Map<String, Command> commands = new LinkedHashMap<String, Command>();
    private ModuleManager manager;
    private Setting<Boolean> enabledSetting;
    private boolean enabled;
    private String lastError;

    static final class Command {
        final String usage;
        final CommandHandler handler;

        Command(String usage, CommandHandler handler) {
            this.usage = usage;
            this.handler = handler;
        }
    }

    protected Module(Category category, String description, Capability... requires) {
        if (category == null || description == null) throw new IllegalArgumentException("category and description required");
        this.category = category;
        this.description = description;
        EnumSet<Capability> set = EnumSet.noneOf(Capability.class);
        Collections.addAll(set, requires);
        this.requires = Collections.unmodifiableSet(set);
    }

    public final String name() {
        return getClass().getSimpleName();
    }

    public final Category category() {
        return category;
    }

    public final String description() {
        return description;
    }

    public final Set<Capability> requires() {
        return requires;
    }

    public final boolean isEnabled() {
        return enabled;
    }

    /** The last error that disabled the module, or null. */
    public final String lastError() {
        return lastError;
    }

    // --- for subclasses

    protected final Host host() {
        return manager.host();
    }

    protected final Random random() {
        return manager.random();
    }

    protected final Scheduler scheduler() {
        return manager.scheduler();
    }

    protected final ModuleManager manager() {
        return manager;
    }

    /** The folder where the client keeps its files (config/skidded), or null: the smoke and the tests write nothing. */
    protected final Path dataDir() {
        return manager.dataDir();
    }

    /**
     * Binds a key (a {@link Keys} name) to enabling and disabling the module. The key also works while the module is
     * disabled, and only if the host has the KEYBOARD capability. null or an empty string unbinds.
     */
    protected final void bindKey(String name) {
        manager.bind(this, name);
    }

    protected final void print(String line) {
        manager.host().print(line);
    }

    /** Declares a setting; its key must start with the module name in lowercase and a dot ("autoclicker.cps"). */
    protected final <T> Setting<T> setting(Setting<T> setting) {
        String prefix = name().toLowerCase(Locale.ROOT) + ".";
        if (!setting.key().startsWith(prefix)) throw new IllegalArgumentException("the key " + setting.key() + " must start with " + prefix);
        return manager.config().register(setting);
    }

    /** Subscribes to an event while the module is active: unsubscription happens by itself on disable. */
    protected final <E> void listen(Class<E> type, EventBus.Listener<? super E> listener) {
        listen(type, EventBus.NORMAL, listener);
    }

    /** Like {@link #listen(Class, EventBus.Listener)}, with a priority: HIGH listens before the others, LOWEST after all of them (it then sees the final cancellation). */
    protected final <E> void listen(Class<E> type, int priority, EventBus.Listener<? super E> listener) {
        // a faulty listener disables its module, like a faulty tick, instead of logging on every event
        subscriptions.add(manager.bus().subscribe(type, priority, (E event) -> {
            try {
                listener.on(event);
            } catch (RuntimeException | LinkageError e) {
                manager.listenerFailed(this, e);
            }
        }));
    }

    /** Declares the module's ".name" command; it only exists while the module is active. */
    protected final void command(String name, String usage, CommandHandler handler) {
        commands.put(name.toLowerCase(Locale.ROOT), new Command(usage, handler));
    }

    /** Called once, at registration: this is where settings and commands are declared (never in onEnable, which replays on every enable). */
    protected void init() {
    }

    protected void onEnable() {
    }

    protected void onDisable() {
    }

    protected void tick() {
    }

    protected void packet(PacketEvent event) {
    }

    protected void render2D(Renderer2D renderer) {
    }

    protected void render3D(Renderer3D renderer) {
    }

    // --- for the manager

    final void attach(ModuleManager manager, Setting<Boolean> enabledSetting) {
        this.manager = manager;
        this.enabledSetting = enabledSetting;
        init();
    }

    final void enableNow() {
        enabled = true;
        lastError = null;
        try {
            onEnable();
        } catch (RuntimeException e) {
            try {
                disableNow();
            } catch (RuntimeException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
        enabledSetting.set(Boolean.TRUE);
    }

    final void disableNow() {
        if (!enabled) return;
        enabled = false;
        enabledSetting.set(Boolean.FALSE);
        try {
            onDisable();
        } finally {
            for (EventBus.Subscription s : subscriptions) s.cancel();
            subscriptions.clear();
        }
    }

    final void fail(Throwable error) {
        lastError = error.getClass().getSimpleName() + (error.getMessage() == null ? "" : ": " + error.getMessage());
    }

    final Map<String, Command> commands() {
        return commands;
    }

    final boolean wasEnabledInConfig() {
        return enabledSetting.get();
    }

    final void runTick() {
        tick();
    }

    final void runPacket(PacketEvent e) {
        packet(e);
    }

    final void runRender2D(Renderer2D r) {
        render2D(r);
    }

    final void runRender3D(Renderer3D r) {
        render3D(r);
    }
}
