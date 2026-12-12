package skidded.core.module;

/**
 * Détecte qu'on a vraiment quitté la partie : le jeu n'est plus « en partie » depuis {@link #LEFT_AFTER} ticks d'affilée. Un
 * changement de dimension ou de serveur coupe la partie un instant sans que le monde change ; ce délai évite qu'un module oublie
 * son état (graine, lancers, minuteur) pour une coupure de quelques ticks.
 */
public final class WorldWatch {
    public static final int LEFT_AFTER = 60;
    private int outside;

    /** À appeler à chaque tick ; vrai une seule fois par absence, au tick où elle atteint LEFT_AFTER. */
    public boolean left(boolean inWorld) {
        if (inWorld) {
            outside = 0;
            return false;
        }
        return outside < LEFT_AFTER && ++outside == LEFT_AFTER;
    }
}
