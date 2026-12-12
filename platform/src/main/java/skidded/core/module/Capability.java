package skidded.core.module;

/**
 * Ce que l'hôte d'une version sait faire. Un module déclare celles dont il a besoin ; il ne s'active que si l'hôte de la version
 * les fournit toutes. Une capacité qu'une version ne peut pas fournir restreint donc la plage des modules qui en dépendent.
 */
public enum Capability {
    /** Envoyer une ligne de chat ou une commande au serveur. */
    CHAT_SEND,
    /** Recevoir le texte des lignes de chat (événement PacketEvent portant un ChatPacket). */
    CHAT_RECEIVE,
    /** Intercepter les lignes tapées par le joueur avant l'envoi (commandes « .nom »). */
    COMMANDS,
    /** Afficher une ligne locale dans le chat, sans l'envoyer. */
    PRINT,
    /** Lire l'état du joueur local. */
    PLAYER,
    /** Lire les entités chargées. */
    ENTITIES,
    /** Lire les blocs, et la cible du réticule. */
    BLOCKS,
    /** Attaquer une entité précise. */
    ATTACK,
    /** Lire, forcer et simuler les touches. */
    INPUT,
    /** Choisir la case de la barre d'objets. */
    SLOT,
    /** Orienter le joueur. */
    ROTATE,
    /** Casser un bloc, poser ou utiliser un objet sur un bloc, utiliser un objet sur une entité. */
    INTERACT,
    /** Lire et manipuler le conteneur ouvert. */
    CONTAINER,
    /** Quitter la partie pour revenir à l'écran titre. */
    RESET,
    /** Recevoir les paquets de vélocité du joueur (événement PacketEvent portant un VelocityPacket, modifiable). */
    VELOCITY,
    /** Lire la latence du joueur. */
    PING,
    /** Dessiner dans le HUD en jeu (Module.render2D). */
    HUD,
    /** Lire l'état d'une touche du clavier par son nom portable (Host.isKeyDown, voir Keys). */
    KEYBOARD
}
