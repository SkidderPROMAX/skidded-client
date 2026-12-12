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
 * Un module : un comportement du client, écrit une fois dans le coeur (Java 8 strict, sans type Minecraft) et branché sur le jeu par
 * l'hôte de chaque version. Il déclare sa plage de versions par {@link Supported} (obligatoire) et les capacités dont il a besoin
 * par le constructeur ; le {@link ModuleManager} ne l'active que dans sa plage et sur un hôte qui fournit ces capacités.
 * Les méthodes onEnable, onDisable, tick, packet, render2D et render3D sont appelées par le gestionnaire seul, sur le fil principal.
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
        if (category == null || description == null) throw new IllegalArgumentException("categorie et description requises");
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

    /** La dernière erreur qui a désactivé le module, ou null. */
    public final String lastError() {
        return lastError;
    }

    // --- pour les sous-classes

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

    /** Le dossier où le client range ses fichiers (config/skidded), ou null : le smoke et les tests n'écrivent rien. */
    protected final Path dataDir() {
        return manager.dataDir();
    }

    /**
     * Lie une touche (un nom de {@link Keys}) à l'activation et à la désactivation du module. La touche marche aussi quand le module est
     * désactivé, et seulement si l'hôte a la capacité KEYBOARD. null ou une chaîne vide délie.
     */
    protected final void bindKey(String name) {
        manager.bind(this, name);
    }

    protected final void print(String line) {
        manager.host().print(line);
    }

    /** Déclare un réglage ; sa clé doit commencer par le nom du module en minuscules et un point (« autoclicker.cps »). */
    protected final <T> Setting<T> setting(Setting<T> setting) {
        String prefix = name().toLowerCase(Locale.ROOT) + ".";
        if (!setting.key().startsWith(prefix)) throw new IllegalArgumentException("la cle " + setting.key() + " doit commencer par " + prefix);
        return manager.config().register(setting);
    }

    /** S'abonne à un événement tant que le module est actif : le désabonnement se fait seul à la désactivation. */
    protected final <E> void listen(Class<E> type, EventBus.Listener<? super E> listener) {
        subscriptions.add(manager.bus().subscribe(type, listener));
    }

    /** Comme {@link #listen(Class, EventBus.Listener)}, avec une priorité : HIGH écoute avant les autres, LOWEST après tous (il voit alors l'annulation finale). */
    protected final <E> void listen(Class<E> type, int priority, EventBus.Listener<? super E> listener) {
        subscriptions.add(manager.bus().subscribe(type, priority, listener));
    }

    /** Déclare la commande « .nom » du module ; elle n'existe que pendant que le module est actif. */
    protected final void command(String name, String usage, CommandHandler handler) {
        commands.put(name.toLowerCase(Locale.ROOT), new Command(usage, handler));
    }

    /** Appelé une fois, à l'enregistrement : c'est ici qu'on déclare les réglages et les commandes (jamais dans onEnable, qui rejoue à chaque activation). */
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

    // --- pour le gestionnaire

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
        lastError = error.getClass().getSimpleName() + (error.getMessage() == null ? "" : " : " + error.getMessage());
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
