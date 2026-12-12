package skidded.core.net;

/**
 * Sending packets to the server, as the core sees it. Each version's host implements it with the native packets
 * (1.8.9: the client's network manager and the entity action packet; 1.16 to 1.21: the client's packet listener).
 * A sent packet does not change the client's local state: actually sprinting or sneaking remains the host's business.
 */
public interface PacketPort {
    /** True when a game is in progress (player and connection exist). The other methods require it. */
    boolean isConnected();

    /** Sends a chat line; a message starting with "/" is a command. IllegalStateException outside a game. */
    void sendChat(String message);

    /** Sends a player action packet. IllegalStateException outside a game. */
    void sendAction(PlayerAction action);
}
