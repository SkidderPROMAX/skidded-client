package skidded.core.module;

import skidded.core.event.CancellableEvent;

/** The local player is about to attack an entity (a click or a module's attack). Cancelling the event suppresses the attack. */
public final class AttackEvent extends CancellableEvent {
    public final int entityId;

    public AttackEvent(int entityId) {
        this.entityId = entityId;
    }
}
