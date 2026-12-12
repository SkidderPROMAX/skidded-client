package skidded.core.net;

import skidded.core.event.CancellableEvent;

/**
 * Un paquet qui passe : émis par l'hôte de la version avant l'envoi (OUTBOUND) ou avant le traitement (INBOUND). Annuler
 * l'événement empêche l'envoi ou le traitement. Le paquet natif reste opaque pour le coeur : seul le code de la version, qui
 * connaît ses classes, sait le lire.
 */
public final class PacketEvent extends CancellableEvent {
    public enum Direction {
        INBOUND, OUTBOUND
    }

    private final Direction direction;
    private final Object packet;

    public PacketEvent(Direction direction, Object packet) {
        if (direction == null || packet == null) throw new IllegalArgumentException("direction et paquet requis");
        this.direction = direction;
        this.packet = packet;
    }

    public Direction direction() {
        return direction;
    }

    /** Le paquet natif de la version. */
    public Object packet() {
        return packet;
    }
}
