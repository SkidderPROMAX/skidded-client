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
 * Marqueur du smoke de la matrice. Le mixin de chaque version l'appelle à trois moments : l'écran titre est prêt
 * (menuReached), l'écran titre se dessine (screenRendered), l'image est complète (frameEnd). Avec -Dskidded.smoke.exit=true
 * (posé par -Pskidded.smoke), le gestionnaire de modules s'active tout seul dès le menu (ce que sa plage et les capacités de
 * l'hôte permettent), la sonde de rendu dessine sur l'écran titre, vérifie les pixels affichés, puis le marqueur contrôle les
 * cibles de mixins et rend la ligne des modules avant de demander l'arrêt normal du jeu ; sans, il ne se passe rien d'autre
 * que les deux lignes du menu. Java 8 strict : commun à toutes les versions.
 */
public final class SmokeMarker {
    public static final String MENU = "[skidded-smoke] menu";
    public static final String PACKET_PORT = "[skidded-smoke] packet-port connected=";
    public static final String RENDER = "[skidded-smoke] ";
    private static final String MIXIN_CONFIG = "skidded-platform.mixins.json";
    private static final String CHAT_PROBE = "[skidded-probe] chat";
    private static final int TICKS_REQUIRED = 5;   // ticks vus depuis le menu : prouve que le crochet de tick est branche
    private static final boolean EXIT = Boolean.getBoolean("skidded.smoke.exit");
    // L'ecran titre se stabilise avant la sonde : le fondu du logo de chargement (1.16 et apres) et celui des widgets du titre
    // recouvriraient ou attenueraient le dessin pendant environ une seconde.
    private static final int SETTLE_FRAMES = 120;
    private static final int FRAME_LIMIT = 600;   // images attendues entre le menu et la sonde avant d'abandonner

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

    /** L'écran titre est prêt. Appelé deux fois sous 1.20.4 et 1.21.11 : seul le premier appel compte. */
    public static void menuReached() {
        if (stage != Stage.WAITING) return;
        System.out.println(MENU);
        // l'hote de la version se charge et lit son etat : hors partie il doit repondre false, et lever ferait echouer le smoke
        System.out.println(PACKET_PORT + new ClientPacketPort().isConnected());
        System.out.flush();
        if (EXIT) {
            selfTest = Platform.manager().selfTest();
            ticksAtMenu = Platform.ticks();
            // un message de chat non encadre doit arriver une fois, et une seule, aux modules : le crochet du chat entrant est applique et lit le bon texte
            Platform.bus().subscribe(PacketEvent.class, new EventBus.Listener<PacketEvent>() {
                @Override
                public void on(PacketEvent event) {
                    if (event.packet() instanceof ChatPacket && ((ChatPacket) event.packet()).text.equals(CHAT_PROBE)) chatSeen++;
                }
            });
            new ClientHost().probeChat(CHAT_PROBE);
            // INPUT : une touche tenue se lit tenue, relachee se lit relachee (les options existent des le menu, pas besoin de partie)
            Host host = Platform.manager().host();
            if (host.capabilities().contains(Capability.INPUT)) {
                host.hold(Key.JUMP, true);
                boolean held = host.isDown(Key.JUMP);
                host.hold(Key.JUMP, false);
                inputOk = held && !host.isDown(Key.JUMP);
            }
            // hors partie, chaque lecture de l'hote repond « rien » au lieu de lever : un module actif des le menu ne doit pas planter le jeu
            try {
                idleOk = !host.inWorld() && host.player() == null && host.entities().isEmpty() && host.block(new BlockPos(0, 64, 0)) == null
                        && host.crosshairEntity() == null && host.crosshairBlock() == null && host.latencyMillis() == -1 && host.container() == null;
            } catch (RuntimeException e) {
                idleOk = false;
            }
        }
        stage = EXIT ? Stage.DRAW : Stage.DONE;
    }

    /** Vrai quand la sonde attend qu'on la dessine : le mixin ne construit son moteur de rendu qu'alors. */
    public static boolean drawing() {
        return stage == Stage.DRAW && frames >= SETTLE_FRAMES;
    }

    /** L'écran titre se dessine : une fois en mode smoke, la sonde dessine par-dessus. */
    public static void screenRendered(Renderer2D renderer) {
        if (!drawing()) return;
        plan = RenderProbe.draw(renderer);
        stage = Stage.VERIFY;
    }

    /** L'image est complète, avant l'échange des tampons. Renvoie true quand le jeu doit s'arrêter. */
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
            System.out.println(RENDER + "render timeout : la sonde n'a pas pu dessiner");
            System.out.flush();
            return true;
        }
        return false;
    }

    /**
     * Charge une a une les cibles de notre configuration de mixins : un mixin sur une classe que le menu n'a pas encore chargee
     * n'est appliqué (ou ne rate) qu'à ce chargement, donc sans cela il échouerait en silence jusqu'à la partie.
     */
    @SuppressWarnings("deprecation")   // shortcut: seul acces public a la config deja chargee (Mixins.getConfigs() se vide des la selection) ; si Mixin le retire, la compilation le dit
    private static String mixinAudit() {
        List<String> targets = new ArrayList<String>();
        List<String> failed = new ArrayList<String>();
        // cette surcharge rend l'objet deja enregistre pour ce nom ; celle qui prend une source de config en recree un, vide
        targets.addAll(Config.create(MIXIN_CONFIG, MixinEnvironment.getDefaultEnvironment()).getConfig().getTargets());
        Collections.sort(targets);
        for (String target : targets) {
            try {
                Class.forName(target, false, SmokeMarker.class.getClassLoader());
            } catch (Throwable e) {   // une erreur d'application de mixin arrive en Error, pas en Exception
                failed.add(target + ":" + e.getClass().getSimpleName());
            }
        }
        return "mixins " + MIXIN_CONFIG + " targets=" + targets + " failed=" + failed + " " + (!targets.isEmpty() && failed.isEmpty() ? "ok" : "KO");
    }
}
