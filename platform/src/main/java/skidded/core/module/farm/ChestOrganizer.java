package skidded.core.module.farm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.ClickType;
import skidded.core.module.ContainerView;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * Trie le conteneur ouvert (coffre, tonneau, shulker : 27 cases ou plus, par multiples de 9) par identifiant d'objet, les cases vides à la
 * fin. Le module avance d'un clic de ramassage toutes les chestorganizer.delay ticks : il prend la pile mal placée, la pose à sa place
 * (en reprenant celle qui y était, puis la dépose), échange après échange, en relisant le conteneur à chaque échange. Il écrit une ligne
 * quand c'est fini, et recommence à l'ouverture suivante.
 *
 * <p>shortcut : le tri est celui des identifiants (ordre alphabétique), pas des quantités ni des fusions de piles ; deux piles du même objet
 * ne sont jamais échangées (un ramassage les fusionnerait). Le curseur doit être vide à l'ouverture : l'hôte ne le lit pas. Plus de
 * trois échanges par case sans y arriver (le serveur refuse les clics) arrête le module avec un message.
 */
@Supported(from = "1.8.9")
public final class ChestOrganizer extends Module {
    private static final int MIN_SLOTS = 27;
    private Setting<Integer> delay;
    private final Deque<Integer> clicks = new ArrayDeque<Integer>();
    private int wait;
    private int swaps;
    private boolean finished;

    public ChestOrganizer() {
        super(Category.FARM, "Trie le conteneur ouvert par identifiant d'objet", Capability.CONTAINER, Capability.PRINT);
    }

    @Override
    protected void init() {
        delay = setting(Setting.integer("chestorganizer.delay", 3, 1, 20));
    }

    @Override
    protected void onEnable() {
        reset();
    }

    private void reset() {
        clicks.clear();
        wait = 0;
        swaps = 0;
        finished = false;
    }

    @Override
    protected void tick() {
        ContainerView c = host().container();
        if (c == null) {
            if (finished || swaps > 0) reset();   // le conteneur s'est fermé : la prochaine ouverture repart de zéro
            return;
        }
        if (c.containerSlots < MIN_SLOTS || c.containerSlots % 9 != 0) return;
        if (wait > 0) {
            wait--;
            return;
        }
        if (!clicks.isEmpty()) {
            host().clickSlot(clicks.poll().intValue(), 0, ClickType.PICKUP);
            wait = clicks.isEmpty() ? delay.get().intValue() : delay.get().intValue() - 1;   // un tick de plus après le dernier clic d'un échange
            return;
        }
        if (finished) return;
        if (swaps >= 3 * c.containerSlots) {
            finished = true;
            print("ChestOrganizer : abandon, le conteneur ne se trie pas (trop d'echanges)");
            return;
        }
        int[] swap = nextSwap(c);
        if (swap == null) {
            finished = true;
            print("ChestOrganizer : trie");
            return;
        }
        plan(c, swap[0], swap[1]);
        swaps++;
    }

    /** Le premier échange {case mal placée, case qui a ce qu'il lui faut}, null si le conteneur est trié. */
    private static int[] nextSwap(ContainerView c) {
        int n = c.containerSlots;
        String[] have = new String[n];
        List<String> items = new ArrayList<String>();
        for (int i = 0; i < n; i++) {
            have[i] = c.slot(i).isEmpty() ? "" : c.slot(i).id;
            if (!have[i].isEmpty()) items.add(have[i]);
        }
        Collections.sort(items);
        for (int i = 0; i < n; i++) {
            String want = i < items.size() ? items.get(i) : "";
            if (have[i].equals(want)) continue;
            for (int j = i + 1; j < n; j++) {
                String wantJ = j < items.size() ? items.get(j) : "";
                if (have[j].equals(want) && !have[j].equals(wantJ)) return new int[] {i, j};
            }
            return null;   // ne peut pas arriver : toutes les cases avant i sont à leur place, un exemplaire de ce qu'il faut est donc plus loin
        }
        return null;
    }

    /** Les clics de ramassage d'un échange : prendre i, poser sur j (en reprenant j), remettre sur i. Une case vide économise un clic. */
    private void plan(ContainerView c, int i, int j) {
        boolean first = !c.slot(i).isEmpty();
        boolean second = !c.slot(j).isEmpty();
        if (first) clicks.add(Integer.valueOf(i));
        clicks.add(Integer.valueOf(j));
        if (!first || second) clicks.add(Integer.valueOf(i));
    }
}
