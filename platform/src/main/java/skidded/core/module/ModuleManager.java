package skidded.core.module;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import skidded.core.config.Config;
import skidded.core.config.Setting;
import skidded.core.event.EventBus;
import skidded.core.net.PacketEvent;
import skidded.core.render.Renderer2D;
import skidded.core.render.Renderer3D;
import skidded.core.schedule.Scheduler;

/**
 * Le registre des modules d'une version. Il connaît l'hôte (donc la version et ses capacités) et applique la règle de la matrice :
 * un module ne s'active que dans sa plage {@link Supported} et si l'hôte fournit les capacités qu'il déclare. Une exception levée
 * par un module le désactive et se compte dans {@link #errorCount()} ; elle ne sort jamais du gestionnaire.
 */
public final class ModuleManager {
    private final Host host;
    private final EventBus bus;
    private final Config config;
    private final Random random;
    private final Scheduler scheduler = new Scheduler();
    private final McVersion version;
    private final Map<String, Module> modules = new LinkedHashMap<String, Module>();
    private final Map<Module, KeyBind> binds = new LinkedHashMap<Module, KeyBind>();
    private final Path dataDir;
    private Runnable onKeyToggle;
    private Long seed;
    private int errors;

    private static final class KeyBind {
        final Module module;
        String key;
        boolean wasDown;

        KeyBind(Module module, String key) {
            this.module = module;
            this.key = key;
        }
    }

    public ModuleManager(Host host, EventBus bus, Config config, Random random) {
        this(host, bus, config, random, null);
    }

    /** dataDir : le dossier des fichiers du client (config/skidded), ou null pour ne rien lire ni écrire (smoke, tests). */
    public ModuleManager(Host host, EventBus bus, Config config, Random random, Path dataDir) {
        this.dataDir = dataDir;
        this.host = host;
        this.bus = bus;
        this.config = config;
        this.random = random;
        this.version = McVersion.parse(host.mcVersion());
        bus.subscribe(PacketEvent.class, new EventBus.Listener<PacketEvent>() {
            @Override
            public void on(PacketEvent event) {
                dispatchPacket(event);
            }
        });
    }

    public Host host() {
        return host;
    }

    public Path dataDir() {
        return dataDir;
    }

    /** Appelé après chaque activation ou désactivation par touche (la plateforme y sauve les réglages, comme après une commande). */
    public void onKeyToggle(Runnable action) {
        this.onKeyToggle = action;
    }

    public EventBus bus() {
        return bus;
    }

    public Config config() {
        return config;
    }

    public Random random() {
        return random;
    }

    public Scheduler scheduler() {
        return scheduler;
    }

    public McVersion version() {
        return version;
    }

    /** La graine du monde, partagée entre modules (SetSeed la lit dans le chat, BastionLocator l'utilise) ; null tant qu'elle est inconnue. */
    public Long seed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
    }

    public int errorCount() {
        return errors;
    }

    // --- registre

    public void register(Module module) {
        String name = module.name();
        if (!name.matches("[A-Za-z][A-Za-z0-9]*")) throw new IllegalArgumentException("nom de module invalide : '" + name + "'");
        String key = name.toLowerCase(Locale.ROOT);
        if (modules.containsKey(key)) throw new IllegalArgumentException("module deja enregistre : " + name);
        Supported range = module.getClass().getAnnotation(Supported.class);
        if (range == null) throw new IllegalArgumentException("module sans @Supported : " + name);
        McVersion from = McVersion.parse(range.from());
        if (!range.to().isEmpty() && McVersion.parse(range.to()).compareTo(from) < 0) throw new IllegalArgumentException("plage inversee : " + name);
        module.attach(this, config.register(Setting.bool(key + ".enabled", false)));
        modules.put(key, module);
    }

    public Module find(String name) {
        return name == null ? null : modules.get(name.toLowerCase(Locale.ROOT));
    }

    public List<Module> all() {
        return Collections.unmodifiableList(new ArrayList<Module>(modules.values()));
    }

    /** « 1.8.9..1.8.9 », « 1.16.1.. » (sans borne haute). */
    public String range(Module module) {
        Supported s = module.getClass().getAnnotation(Supported.class);
        return s.from() + ".." + s.to();
    }

    public boolean inRange(Module module) {
        Supported s = module.getClass().getAnnotation(Supported.class);
        return version.isAtLeast(McVersion.parse(s.from())) && (s.to().isEmpty() || version.isAtMost(McVersion.parse(s.to())));
    }

    /** Pourquoi le module ne peut pas s'activer sur cette version et cet hôte, ou null s'il le peut. */
    public String refusal(Module module) {
        if (!inRange(module)) return "hors plage (" + range(module) + ", version " + version + ")";
        List<String> missing = new ArrayList<String>();
        for (Capability c : module.requires()) {
            if (!host.capabilities().contains(c)) missing.add(c.name());
        }
        return missing.isEmpty() ? null : "capacite manquante : " + missing;
    }

    // --- activation

    /** Active le module ; renvoie null si c'est fait (ou déjà fait), sinon la raison du refus. */
    public String enable(String name) {
        Module m = find(name);
        if (m == null) return "module inconnu : " + name;
        if (m.isEnabled()) return null;
        String refusal = refusal(m);
        if (refusal != null) return refusal;
        try {
            m.enableNow();
        } catch (RuntimeException e) {
            errors++;
            m.fail(e);
            return "echec a l'activation : " + m.lastError();
        }
        return null;
    }

    public void disable(String name) {
        Module m = find(name);
        if (m == null || !m.isEnabled()) return;
        try {
            m.disableNow();
        } catch (RuntimeException e) {
            errors++;
            m.fail(e);
        }
    }

    /** Active les modules que le fichier de config marque actifs (à appeler après Config.load) ; renvoie les refus. */
    public List<String> restoreFromConfig() {
        List<String> refused = new ArrayList<String>();
        for (Module m : all()) {
            if (!m.wasEnabledInConfig() || m.isEnabled()) continue;
            String why = enable(m.name());
            if (why != null) refused.add(m.name() + " : " + why);
        }
        return refused;
    }

    private List<Module> enabledModules() {
        List<Module> list = new ArrayList<Module>();
        for (Module m : modules.values()) {
            if (m.isEnabled()) list.add(m);
        }
        return list;
    }

    private void fail(Module m, String phase, Throwable error) {
        errors++;
        m.fail(error);
        try {
            m.disableNow();
        } catch (RuntimeException ignored) {
            // le module est déjà en faute : sa désactivation ne doit pas en faire une seconde
        }
        try {
            host.print("[skidded] " + m.name() + " desactive (" + phase + ") : " + m.lastError());
        } catch (RuntimeException ignored) {
            System.err.println("[skidded] " + m.name() + " desactive (" + phase + ") : " + m.lastError());
        }
    }

    // --- touches liées

    void bind(Module module, String key) {
        if (key == null || key.isEmpty()) {
            binds.remove(module);
            return;
        }
        if (!Keys.valid(key)) throw new IllegalArgumentException("touche inconnue : " + key + " (permises : " + Keys.names() + ")");
        KeyBind b = binds.get(module);
        if (b == null) binds.put(module, new KeyBind(module, key));
        else b.key = key;   // wasDown reste : changer de touche pendant qu'elle est tenue ne la rejoue pas
    }

    /** Front montant de chaque touche liée : le module bascule, qu'il soit actif ou non. Une faute de l'hôte coupe les touches, jamais le jeu. */
    private void pollKeys() {
        if (binds.isEmpty() || !host.capabilities().contains(Capability.KEYBOARD)) return;
        try {
            for (KeyBind b : new ArrayList<KeyBind>(binds.values())) {   // un module qui change sa touche pendant la bascule modifie binds
                boolean down = host.isKeyDown(b.key);
                boolean pressed = down && !b.wasDown;
                b.wasDown = down;
                if (!pressed || refusal(b.module) != null) continue;
                toggleModule(b.module);
                if (onKeyToggle != null) onKeyToggle.run();
            }
        } catch (RuntimeException | LinkageError e) {
            errors++;
            binds.clear();
            System.err.println("[skidded] touches liees coupees : " + e);
        }
    }

    // --- cycle de jeu

    public void tick() {
        pollKeys();
        scheduler.tick();
        for (Module m : enabledModules()) {
            if (!m.isEnabled()) continue;
            try {
                m.runTick();
            } catch (RuntimeException | LinkageError e) {
                fail(m, "tick", e);
            }
        }
    }

    private void dispatchPacket(PacketEvent event) {
        for (Module m : enabledModules()) {
            if (!m.isEnabled()) continue;
            try {
                m.runPacket(event);
            } catch (RuntimeException | LinkageError e) {
                fail(m, "packet", e);
            }
        }
    }

    public void render2D(Renderer2D renderer) {
        for (Module m : enabledModules()) {
            if (!m.isEnabled()) continue;
            try {
                m.runRender2D(renderer);
            } catch (RuntimeException | LinkageError e) {
                fail(m, "render2D", e);
            }
        }
    }

    public void render3D(Renderer3D renderer) {
        for (Module m : enabledModules()) {
            if (!m.isEnabled()) continue;
            try {
                m.runRender3D(renderer);
            } catch (RuntimeException | LinkageError e) {
                fail(m, "render3D", e);
            }
        }
    }

    // --- commandes du joueur : « .toggle nom », « .modules », « .set cle valeur », puis celles des modules actifs

    /** Traite une ligne tapée par le joueur ; vrai si c'est une commande (l'hôte ne l'envoie alors pas au serveur). */
    public boolean command(String line) {
        if (line == null || line.length() < 2 || line.charAt(0) != '.' || !Character.isLetter(line.charAt(1))) return false;
        String[] tokens = line.substring(1).trim().split("\\s+");
        String name = tokens[0].toLowerCase(Locale.ROOT);
        String[] args = Arrays.copyOfRange(tokens, 1, tokens.length);
        try {
            if (name.equals("toggle") || name.equals("t")) toggle(args);
            else if (name.equals("modules") || name.equals("m")) listModules();
            else if (name.equals("set")) set(args);
            else if (name.equals("help") || name.equals("h")) help();
            else runModuleCommand(name, args);
        } catch (RuntimeException e) {
            errors++;
            host.print("[skidded] ." + name + " : " + e);
        }
        return true;
    }

    private void toggle(String[] args) {
        if (args.length != 1) {
            host.print("usage : .toggle <module>");
            return;
        }
        Module m = find(args[0]);
        if (m == null) {
            host.print("module inconnu : " + args[0]);
            return;
        }
        toggleModule(m);
    }

    private void toggleModule(Module m) {
        if (m.isEnabled()) {
            disable(m.name());
            host.print(m.name() + " : desactive");
            return;
        }
        String why = enable(m.name());
        host.print(m.name() + (why == null ? " : active" : " : refuse, " + why));
    }

    private void listModules() {
        int hidden = 0;
        for (Module m : modules.values()) {
            if (refusal(m) != null) {
                hidden++;
                continue;
            }
            host.print((m.isEnabled() ? "[x] " : "[ ] ") + m.name() + " (" + m.category() + ", " + range(m) + ") : " + m.description());
        }
        if (hidden > 0) host.print(hidden + " module(s) indisponible(s) sur " + version);
    }

    private void set(String[] args) {
        if (args.length != 2) {
            host.print("usage : .set <module.reglage> <valeur>");
            return;
        }
        Setting<?> s = config.find(args[0].toLowerCase(Locale.ROOT));
        if (s == null) {
            host.print("reglage inconnu : " + args[0]);
            return;
        }
        host.print(s.deserialize(args[1]) ? args[0] + " = " + s.serialize() : "valeur invalide pour " + args[0] + " : " + args[1]);
    }

    private void help() {
        host.print(".toggle <module> | .modules | .set <module.reglage> <valeur> | .help");
        for (Module m : enabledModules()) {
            for (Map.Entry<String, Module.Command> c : m.commands().entrySet()) host.print("." + c.getKey() + " " + c.getValue().usage + "  (" + m.name() + ")");
        }
    }

    private void runModuleCommand(String name, String[] args) {
        for (Module m : enabledModules()) {
            Module.Command c = m.commands().get(name);
            if (c != null) {
                c.handler.run(args);
                return;
            }
        }
        host.print("commande inconnue : ." + name + " (.help)");
    }

    // --- smoke : la règle de la matrice, vérifiée sur le vrai hôte de la version

    /** Active tout ce qui peut l'être (sans écrire la config) et compare au calcul indépendant de la plage ; finish() désactive et rend la ligne du smoke. */
    public SelfTest selfTest() {
        return new SelfTest();
    }

    public final class SelfTest {
        private final List<String> enabled = new ArrayList<String>();
        private final List<String> refused = new ArrayList<String>();
        private final List<String> wasEnabled = new ArrayList<String>();
        private final int errorsBefore = errors;
        private boolean consistent = true;

        SelfTest() {
            for (Module m : all()) {
                if (m.isEnabled()) wasEnabled.add(m.name());
                boolean allowed = allowedByDeclaration(m);
                String why = m.isEnabled() ? null : enable(m.name());
                if (allowed != (why == null)) consistent = false;
                if (why == null) enabled.add(m.name());
                else refused.add(m.name() + ":" + (inRange(m) ? "cap" : "range"));
            }
        }

        // Recalcul volontairement séparé de refusal() : la plage relue de l'annotation, les capacités de l'hôte.
        private boolean allowedByDeclaration(Module m) {
            Supported s = m.getClass().getAnnotation(Supported.class);
            McVersion v = McVersion.parse(host.mcVersion());
            boolean inside = v.compareTo(McVersion.parse(s.from())) >= 0 && (s.to().isEmpty() || v.compareTo(McVersion.parse(s.to())) <= 0);
            return inside && host.capabilities().containsAll(m.requires());
        }

        /** Désactive ce que le test a activé et renvoie la ligne : ok seulement si activation et plage concordent, sans erreur, et si le jeu a bien tické. */
        public String finish(boolean ticked) {
            for (Module m : all()) {
                if (m.isEnabled() && !wasEnabled.contains(m.name())) disable(m.name());
                if (m.isEnabled() != wasEnabled.contains(m.name())) consistent = false;
            }
            Collections.sort(enabled);
            Collections.sort(refused);
            List<String> caps = new ArrayList<String>();
            for (Capability c : host.capabilities()) caps.add(c.name());
            Collections.sort(caps);
            int newErrors = errors - errorsBefore;
            boolean ok = consistent && newErrors == 0 && ticked;
            return "modules version=" + host.mcVersion() + " caps=" + caps + " enabled=" + enabled + " refused=" + refused
                    + " errors=" + newErrors + " ticked=" + (ticked ? "yes" : "no") + " " + (ok ? "ok" : "KO");
        }
    }
}
