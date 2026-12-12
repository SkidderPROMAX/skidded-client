package skidded.core.module;

import java.util.List;
import java.util.Set;
import skidded.core.math.BlockPos;
import skidded.core.net.PacketPort;

/**
 * The game, as a module sees it. One implementation per version family (1.8.9: Feather; 1.16 to 1.21: Mojang). All methods
 * are called from the game's main thread. Reads outside a game return null or an empty list; actions outside a game do nothing.
 * A method only makes sense if capabilities() contains the capability that covers it.
 */
public interface Host {
    /** The Minecraft version that is running ("1.16.5"). */
    String mcVersion();

    Set<Capability> capabilities();

    /** Monotonic clock in nanoseconds (System.nanoTime for a real host). */
    long nanos();

    boolean inWorld();

    // PLAYER, ENTITIES, BLOCKS, PING

    PlayerView player();

    List<EntityView> entities();

    BlockView block(BlockPos pos);

    /** The entity under the crosshair, or null. */
    EntityView crosshairEntity();

    /** The block under the crosshair, or null. */
    BlockPos crosshairBlock();

    /** The player's latency in milliseconds, -1 if unknown. */
    int latencyMillis();

    /** CHAT_SEND */
    PacketPort packets();

    /** PRINT: a local line in the chat, without sending it. */
    void print(String line);

    // INPUT

    boolean isDown(Key key);

    /** KEYBOARD: true if the key is down right now; name is one of the {@link Keys} names. */
    boolean isKeyDown(String name);

    /** A virtual click, handled on the game's next tick as if the key had been pressed then released. */
    void click(Key key);

    /** Forces the state of a key, until the player changes it or the module releases it. */
    void hold(Key key, boolean down);

    /** SLOT: selects hotbar slot 0 to 8. */
    void selectSlot(int slot);

    /** ROTATE: orients the player (degrees, yaw 0 towards +z). */
    void setRotation(double yaw, double pitch);

    /** ATTACK: attacks the entity and swings the arm. */
    void attack(int entityId);

    // INTERACT

    /** Keeps breaking this block (survival mode: one call per tick until it breaks). */
    void breakBlock(BlockPos pos);

    /** Right-click on the block's top face with the held item: place, plant, use. */
    void useBlock(BlockPos pos);

    /** Right-click on an entity with the held item: feed, shear. */
    void useEntity(int entityId);

    // CONTAINER

    /** The open container, or null. */
    ContainerView container();

    void clickSlot(int slot, int button, ClickType type);

    /** RESET: leaves the game, back to the title screen. */
    void resetWorld();
}
