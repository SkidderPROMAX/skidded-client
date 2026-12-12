package skidded.core.module;

import java.util.function.Predicate;

/**
 * La case active de la barre d'objets : un module la change pour une action, puis la rend. Si le joueur a pris une autre case entre-temps,
 * c'est la sienne qui compte et rien n'est rendu.
 */
public final class Hotbar {
    private int original = -1;
    private int forced = -1;

    /** La première case de la barre dont l'identifiant d'objet passe le test, -1 s'il n'y en a pas. */
    public static int find(PlayerView me, Predicate<String> test) {
        for (int i = 0; i < 9; i++) {
            ItemView item = me.hotbar(i);
            if (!item.isEmpty() && test.test(item.id)) return i;
        }
        return -1;
    }

    /** Passe sur la case donnée en retenant celle d'avant ; rien à faire si elle est déjà active. */
    public void select(Host host, PlayerView me, int slot) {
        if (me.selectedSlot == slot) return;
        if (original >= 0 && me.selectedSlot != forced) original = -1;   // le joueur a changé de case : celle d'avant n'est plus la sienne
        if (original < 0) original = me.selectedSlot;
        host.selectSlot(slot);
        forced = slot;
    }

    /** Vrai tant qu'une case d'origine est retenue. */
    public boolean active() {
        return original >= 0;
    }

    /** Rend la case d'origine, sauf si le joueur en a pris une autre ; oublie dans tous les cas. */
    public void restore(Host host, PlayerView me) {
        if (original >= 0 && me.selectedSlot == forced) host.selectSlot(original);
        original = -1;
        forced = -1;
    }
}
