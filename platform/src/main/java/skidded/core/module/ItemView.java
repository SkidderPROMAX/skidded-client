package skidded.core.module;

/** A stack of items: the id without namespace ("ender_pearl"), the count. */
public final class ItemView {
    public static final ItemView EMPTY = new ItemView("", 0);

    public final String id;
    public final int count;

    public ItemView(String id, int count) {
        if (id == null) throw new IllegalArgumentException("id required");
        this.id = id;
        this.count = count;
    }

    public boolean isEmpty() {
        return count <= 0 || id.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof ItemView)) return false;
        ItemView v = (ItemView) o;
        return count == v.count && id.equals(v.id);
    }

    @Override
    public int hashCode() {
        return 31 * id.hashCode() + count;
    }

    @Override
    public String toString() {
        return isEmpty() ? "empty" : count + "x " + id;
    }
}
