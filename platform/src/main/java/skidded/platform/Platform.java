package skidded.platform;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Random;
import skidded.core.config.Config;
import skidded.core.event.EventBus;
import skidded.core.module.AttackEvent;
import skidded.core.module.Host;
import skidded.core.module.Module;
import skidded.core.module.ModuleManager;
import skidded.core.module.Modules;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;
import skidded.core.net.VelocityPacket;
import skidded.core.render.Renderer2D;

/**
 * Le point d'entrée des crochets : les mixins de chaque version n'appellent que cette classe, qui tient le gestionnaire de modules
 * et le bus d'événements de la version. Aucun type Minecraft ici : commun aux cinq versions. Un crochet ne lève jamais dans le jeu.
 */
public final class Platform {
    /** Retours de velocity() : le jeu applique la vélocité du serveur, ou celle que les modules ont changée, ou aucune. */
    public static final int VELOCITY_KEEP = 0;
    public static final int VELOCITY_REPLACE = 1;
    public static final int VELOCITY_DROP = 2;

    private static final EventBus BUS = new EventBus();
    private static ModuleManager manager;
    private static Config config;
    private static Path configFile;
    private static int ticks;
    private static boolean broken;
    private static boolean ownOutput;   // un message que la plateforme affiche elle-meme : aucun module ne le relit
    private static boolean inChat;
    private static boolean inAttack;

    private Platform() {
    }

    /** file : le fichier de réglages (null : ni lecture ni écriture, c'est le cas du smoke). */
    public static synchronized void init(Host host, Path file) {
        if (manager != null) throw new IllegalStateException("plateforme deja initialisee");
        Config c = new Config();
        // les fichiers du client (config/skidded/...) : un dossier voisin du fichier de reglages ; sans fichier (smoke), aucun dossier
        ModuleManager m = new ModuleManager(host, BUS, c, new Random(), file == null ? null : file.toAbsolutePath().getParent().resolve("skidded"));
        m.onKeyToggle(new Runnable() {
            @Override
            public void run() {
                save();   // comme apres une commande : l'etat des modules survit au redemarrage
            }
        });
        for (Module module : Modules.create()) m.register(module);
        if (file != null) {
            try {
                for (String problem : c.load(file)) System.err.println("[skidded] " + file + " : " + problem);
            } catch (IOException e) {
                System.err.println("[skidded] reglages illisibles : " + e);
            }
            for (String refused : m.restoreFromConfig()) System.err.println("[skidded] module non restaure : " + refused);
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

    /** Nombre de ticks du jeu vus par la plateforme : le smoke s'en sert pour savoir que le crochet de tick est branché. */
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

    /** L'hôte encadre ainsi ses propres affichages (print) : ils repassent par le crochet du chat, et les modules ne doivent pas s'y reconnaître. */
    public static void ownOutput(boolean on) {
        ownOutput = on;
    }

    /** Un message vient de s'afficher dans le chat (texte brut) : les modules le reçoivent comme un ChatPacket entrant. */
    public static void chatReceived(String text) {
        ModuleManager m = manager;
        if (m == null || broken || ownOutput || inChat || text == null) return;
        inChat = true;   // un module qui répond en affichant ne relance pas la distribution
        try {
            BUS.post(new PacketEvent(PacketEvent.Direction.INBOUND, new ChatPacket(text)));
        } catch (RuntimeException | LinkageError e) {
            fault("chat", e);
        } finally {
            inChat = false;
        }
    }

    /**
     * Le joueur local va attaquer l'entité : vrai si un module annule l'attaque. Une attaque lancée par un module (Host.attack) passe
     * aussi par ici, mais ne relance pas la distribution : un module qui réagit à une attaque en attaquant ne boucle pas.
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
            fault("attaque", e);
            return false;
        } finally {
            inAttack = false;
        }
    }

    /** La vélocité que le serveur impose au joueur local, en blocs par tick : VELOCITY_KEEP, REPLACE (lire x, y, z du paquet) ou DROP. */
    public static int velocity(VelocityPacket packet) {
        ModuleManager m = manager;
        if (m == null || broken) return VELOCITY_KEEP;
        try {
            PacketEvent event = new PacketEvent(PacketEvent.Direction.INBOUND, packet);
            BUS.post(event);
            if (event.isCancelled()) return VELOCITY_DROP;
            return packet.changed() ? VELOCITY_REPLACE : VELOCITY_KEEP;
        } catch (RuntimeException | LinkageError e) {
            fault("velocite", e);
            return VELOCITY_KEEP;
        }
    }

    /** Une ligne tapée par le joueur : vrai si c'est une commande « .nom », que l'hôte ne doit alors pas envoyer au serveur. */
    public static boolean command(String line) {
        ModuleManager m = manager;
        if (m == null || broken) return false;
        try {
            if (!m.command(line)) return false;
        } catch (RuntimeException | LinkageError e) {
            fault("commande", e);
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
            System.err.println("[skidded] reglages non ecrits : " + e);
        }
    }

    // Une faute du gestionnaire lui-même (pas d'un module : ceux-là sont isolés) coupe la plateforme plutôt que de planter le jeu.
    private static void fault(String where, Throwable e) {
        broken = true;
        System.err.println("[skidded] plateforme coupee (" + where + ") : " + e);
    }
}
