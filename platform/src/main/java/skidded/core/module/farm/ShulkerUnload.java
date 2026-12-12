package skidded.core.module.farm;

import java.util.Locale;
import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.ClickType;
import skidded.core.module.ContainerView;
import skidded.core.module.Module;
import skidded.core.module.Supported;

/**
 * Empties the open shulker box into the inventory: the screen title contains shulkerunload.title ("shulker", case-insensitive),
 * and the module moves one stack at a time, with a quick click, every shulkerunload.delay ticks. If the inventory is full
 * (the click moves nothing), it stops after two passes and says so.
 *
 * <p>Shulkers only exist from 1.11: the module is refused on 1.8.9. shortcut: the title is the screen's title in the client's
 * language; a language whose word does not contain "shulker" requires setting shulkerunload.title.
 */
@Supported(from = "1.11")
public final class ShulkerUnload extends Module {
    private Setting<String> title;
    private Setting<Integer> delay;
    private int wait;
    private int clicks;
    private boolean warned;

    public ShulkerUnload() {
        super(Category.FARM, "Vide la boite de shulker ouverte dans l'inventaire", Capability.CONTAINER, Capability.PRINT);
    }

    @Override
    protected void init() {
        title = setting(Setting.string("shulkerunload.title", "shulker"));
        delay = setting(Setting.integer("shulkerunload.delay", 2, 1, 20));
    }

    @Override
    protected void onEnable() {
        reset();
    }

    private void reset() {
        wait = 0;
        clicks = 0;
        warned = false;
    }

    @Override
    protected void tick() {
        ContainerView c = host().container();
        if (c == null) {
            reset();
            return;
        }
        if (!c.title.toLowerCase(Locale.ROOT).contains(title.get().toLowerCase(Locale.ROOT))) return;
        if (wait > 0) {
            wait--;
            return;
        }
        for (int i = 0; i < c.containerSlots; i++) {
            if (c.slot(i).isEmpty()) continue;
            if (clicks >= 2 * c.containerSlots) {
                if (!warned) print("ShulkerUnload : inventaire plein ?");
                warned = true;
                return;
            }
            host().clickSlot(i, 0, ClickType.QUICK_MOVE);
            clicks++;
            wait = delay.get().intValue() - 1;
            return;
        }
    }
}
