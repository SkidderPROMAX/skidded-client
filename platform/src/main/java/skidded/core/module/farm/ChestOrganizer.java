package skidded.core.module.farm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.ClickType;
import skidded.core.module.ContainerView;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * Sorts the open container (chest, barrel, shulker: 27 slots or more, in multiples of 9) by item id, empty slots at the
 * end. The module advances by one pickup click every chestorganizer.delay ticks: it takes the misplaced stack, puts it in its place
 * (picking up the one that was there, then putting it down), swap after swap, re-reading the container on each swap. It prints a line
 * when done, and starts over on the next opening.
 *
 * <p>shortcut: the sort is by id (alphabetical order), not by quantity or stack merging; two stacks of the same item
 * are never swapped (a pickup would merge them). The cursor must be empty on opening: the host does not read it. More than
 * three swaps per slot without getting there (the server refuses the clicks) stops the module with a message.
 *
 * <p>Only screens whose title contains one of the words of chestorganizer.titles (comma-separated, case-insensitive) are sorted:
 * server menus drawn as chests ("Shop", "Kits"...) are left alone. shortcut: the title is in the client's language.
 */
@Supported(from = "1.8.9")
public final class ChestOrganizer extends Module {
    private static final int MIN_SLOTS = 27;
    private Setting<Integer> delay;
    private Setting<String> titles;
    private final Deque<Integer> clicks = new ArrayDeque<Integer>();
    private int wait;
    private int swaps;
    private boolean finished;

    public ChestOrganizer() {
        super(Category.FARM, "Sorts the open container by item identifier", Capability.CONTAINER, Capability.PRINT);
    }

    @Override
    protected void init() {
        delay = setting(Setting.integer("chestorganizer.delay", 3, 1, 20));
        titles = setting(Setting.string("chestorganizer.titles", "chest,barrel,shulker"));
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
            if (finished || swaps > 0) reset();   // the container closed: the next opening starts from scratch
            return;
        }
        if (c.containerSlots < MIN_SLOTS || c.containerSlots % 9 != 0 || !titled(c.title)) return;
        if (wait > 0) {
            wait--;
            return;
        }
        if (!clicks.isEmpty()) {
            host().clickSlot(clicks.poll().intValue(), 0, ClickType.PICKUP);
            wait = clicks.isEmpty() ? delay.get().intValue() : delay.get().intValue() - 1;   // one more tick after the last click of a swap
            return;
        }
        if (finished) return;
        if (swaps >= 3 * c.containerSlots) {
            finished = true;
            print("ChestOrganizer: giving up, the container does not sort (too many swaps)");
            return;
        }
        int[] swap = nextSwap(c);
        if (swap == null) {
            finished = true;
            print("ChestOrganizer: sorted");
            return;
        }
        plan(c, swap[0], swap[1]);
        swaps++;
    }

    /** The first swap {misplaced slot, slot that holds what it needs}, null if the container is sorted. */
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
            return null;   // cannot happen: all slots before i are in place, so a copy of what is needed lies further on
        }
        return null;
    }

    /** The pickup clicks of a swap: take i, put on j (picking up j), put back on i. An empty slot saves a click. */
    private void plan(ContainerView c, int i, int j) {
        boolean first = !c.slot(i).isEmpty();
        boolean second = !c.slot(j).isEmpty();
        if (first) clicks.add(Integer.valueOf(i));
        clicks.add(Integer.valueOf(j));
        if (!first || second) clicks.add(Integer.valueOf(i));
    }

    private boolean titled(String title) {
        String t = title == null ? "" : title.toLowerCase(Locale.ROOT);
        for (String word : titles.get().toLowerCase(Locale.ROOT).split(",")) {
            if (!word.trim().isEmpty() && t.contains(word.trim())) return true;
        }
        return false;
    }
}
