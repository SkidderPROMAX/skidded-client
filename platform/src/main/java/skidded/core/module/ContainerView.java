package skidded.core.module;

/** Le conteneur ouvert : d'abord ses propres cases (coffre, shulker), puis les 27 cases de l'inventaire et les 9 de la barre d'objets. */
public final class ContainerView {
    public final String title;
    public final int containerSlots;
    private final ItemView[] slots;

    public ContainerView(String title, int containerSlots, ItemView[] slots) {
        if (slots == null || containerSlots < 0 || slots.length != containerSlots + 36) throw new IllegalArgumentException("cases incoherentes");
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
