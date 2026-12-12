package skidded.core.module;

import skidded.core.event.CancellableEvent;

/** Le joueur local est sur le point d'attaquer une entité (clic ou attaque d'un module). Annuler l'événement supprime l'attaque. */
public final class AttackEvent extends CancellableEvent {
    public final int entityId;

    public AttackEvent(int entityId) {
        this.entityId = entityId;
    }
}
