package skidded.core.module;

import java.util.List;
import java.util.Set;
import skidded.core.math.BlockPos;
import skidded.core.net.PacketPort;

/**
 * Le jeu, tel qu'un module le voit. Une implémentation par famille de versions (1.8.9 : Feather ; 1.16 à 1.21 : Mojang). Toutes les
 * méthodes s'appellent depuis le fil principal du jeu. Les lectures hors partie renvoient null ou une liste vide ; les actions hors
 * partie ne font rien. Une méthode n'a de sens que si capabilities() contient la capacité qui la couvre.
 */
public interface Host {
    /** La version de Minecraft qui tourne (« 1.16.5 »). */
    String mcVersion();

    Set<Capability> capabilities();

    /** Horloge monotone en nanosecondes (System.nanoTime pour un vrai hôte). */
    long nanos();

    boolean inWorld();

    // PLAYER, ENTITIES, BLOCKS, PING

    PlayerView player();

    List<EntityView> entities();

    BlockView block(BlockPos pos);

    /** L'entité visée par le réticule, ou null. */
    EntityView crosshairEntity();

    /** Le bloc visé par le réticule, ou null. */
    BlockPos crosshairBlock();

    /** La latence du joueur en millisecondes, -1 si inconnue. */
    int latencyMillis();

    /** CHAT_SEND */
    PacketPort packets();

    /** PRINT : une ligne locale dans le chat, sans l'envoyer. */
    void print(String line);

    // INPUT

    boolean isDown(Key key);

    /** KEYBOARD : vrai si la touche est enfoncée en ce moment ; name est l'un des noms de {@link Keys}. */
    boolean isKeyDown(String name);

    /** Un clic virtuel, traité au prochain tick du jeu comme si la touche avait été pressée puis relâchée. */
    void click(Key key);

    /** Force l'état d'une touche, jusqu'à ce que le joueur la change ou que le module la relâche. */
    void hold(Key key, boolean down);

    /** SLOT : choisit la case 0 à 8 de la barre d'objets. */
    void selectSlot(int slot);

    /** ROTATE : oriente le joueur (degrés, yaw 0 vers +z). */
    void setRotation(double yaw, double pitch);

    /** ATTACK : attaque l'entité et balance le bras. */
    void attack(int entityId);

    // INTERACT

    /** Continue de casser ce bloc (mode survie : un appel par tick jusqu'à ce qu'il casse). */
    void breakBlock(BlockPos pos);

    /** Clic droit sur la face supérieure du bloc avec l'objet en main : poser, planter, utiliser. */
    void useBlock(BlockPos pos);

    /** Clic droit sur une entité avec l'objet en main : nourrir, tondre. */
    void useEntity(int entityId);

    // CONTAINER

    /** Le conteneur ouvert, ou null. */
    ContainerView container();

    void clickSlot(int slot, int button, ClickType type);

    /** RESET : quitte la partie, retour à l'écran titre. */
    void resetWorld();
}
