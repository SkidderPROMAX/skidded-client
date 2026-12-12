package skidded.core.net;

/**
 * Envoi de paquets vers le serveur, tel que le coeur le voit. L'hôte de chaque version l'implémente avec les paquets natifs
 * (1.8.9 : le gestionnaire réseau du client et le paquet d'action d'entité ; 1.16 à 1.21 : l'écouteur de paquets du client).
 * Un paquet envoyé ne change pas l'état local du client : sprinter ou s'accroupir pour de bon reste l'affaire de l'hôte.
 */
public interface PacketPort {
    /** Vrai quand une partie est en cours (joueur et connexion existent). Les autres méthodes l'exigent. */
    boolean isConnected();

    /** Envoie une ligne de chat ; un message qui commence par « / » est une commande. IllegalStateException hors partie. */
    void sendChat(String message);

    /** Envoie un paquet d'action de joueur. IllegalStateException hors partie. */
    void sendAction(PlayerAction action);
}
