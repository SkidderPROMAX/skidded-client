package skidded.core.module;

/**
 * What the host of a version can do. A module declares the ones it needs; it only activates if the version's host provides them
 * all. A capability a version cannot provide therefore narrows the range of the modules that depend on it.
 */
public enum Capability {
    /** Send a chat line or a command to the server. */
    CHAT_SEND,
    /** Receive the text of chat lines (PacketEvent carrying a ChatPacket). */
    CHAT_RECEIVE,
    /** Intercept the lines typed by the player before they are sent (".name" commands). */
    COMMANDS,
    /** Show a local line in the chat, without sending it. */
    PRINT,
    /** Read the local player's state. */
    PLAYER,
    /** Read the loaded entities. */
    ENTITIES,
    /** Read blocks, and the crosshair target. */
    BLOCKS,
    /** Attack a specific entity. */
    ATTACK,
    /** Read, force and simulate keys. */
    INPUT,
    /** Choose the hotbar slot. */
    SLOT,
    /** Orient the player. */
    ROTATE,
    /** Break a block, place or use an item on a block, use an item on an entity. */
    INTERACT,
    /** Read and manipulate the open container. */
    CONTAINER,
    /** Leave the game and return to the title screen. */
    RESET,
    /** Receive the player's velocity packets (PacketEvent carrying a VelocityPacket, modifiable). */
    VELOCITY,
    /** Read the player's latency. */
    PING,
    /** Draw in the in-game HUD (Module.render2D). */
    HUD,
    /** Read the state of a keyboard key by its portable name (Host.isKeyDown, see Keys). */
    KEYBOARD
}
