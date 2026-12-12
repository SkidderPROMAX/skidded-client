package skidded.core.module;

/** Le genre d'une entité, tel que l'hôte de la version le déduit de ses classes. Fermé : un module ne dépend d'aucun nom de classe. */
public enum EntityKind {
    PLAYER, MONSTER, ANIMAL, SHEEP, EYE_OF_ENDER, ENDER_PEARL, FISHING_BOBBER, ITEM, OTHER
}
