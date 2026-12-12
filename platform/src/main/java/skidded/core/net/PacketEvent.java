package skidded.core.net;

import skidded.core.event.CancellableEvent;

/**
 * A packet going through: emitted by the version's host before sending (OUTBOUND) or before processing (INBOUND). Canceling
 * the event prevents the sending or the processing. The native packet stays opaque to the core: only the version's code, which
 * knows its classes, can read it.
 */
public final class PacketEvent extends CancellableEvent {
    public enum Direction {
        INBOUND, OUTBOUND
    }

    private final Direction direction;
    private final Object packet;

    public PacketEvent(Direction direction, Object packet) {
        if (direction == null || packet == null) throw new IllegalArgumentException("direction and packet required");
        this.direction = direction;
        this.packet = packet;
    }

    public Direction direction() {
        return direction;
    }

    /** The version's native packet. */
    public Object packet() {
        return packet;
    }
}
