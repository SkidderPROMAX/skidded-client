package skidded.core.module;

/** The open container: its own slots first (chest, shulker), then the 27 inventory slots and the 9 hotbar slots. */
public final class ContainerView {
    public final String title;
    public final int containerSlots;
    private final ItemView[] slots;

    public ContainerView(String title, int containerSlots, ItemView[] slots) {
        if (slots == null || containerSlots < 0 || slots.length != containerSlots + 36) throw new IllegalArgumentException("inconsistent slots");
        this.title = title;
        this.containerSlots = containerSlots;
        this.slots = slots.clone();
    }

    public int size() {
        return slots.length;
    }

    public ItemView slot(int index) {
        return slots[index];
    }
}
