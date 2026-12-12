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
 * Vide dans l'inventaire la boîte de shulker ouverte : le titre de l'écran contient shulkerunload.title (« shulker », sans tenir compte de
 * la casse), et le module déplace une pile à la fois, d'un clic rapide, toutes les shulkerunload.delay ticks. Si l'inventaire est plein
 * (le clic ne déplace rien), il s'arrête après deux passes et le dit.
 *
 * <p>Les shulkers n'existent qu'à partir de 1.11 : le module est refusé en 1.8.9. shortcut : le titre est celui de l'écran dans la langue du
 * client ; une langue dont le mot ne contient pas « shulker » demande de régler shulkerunload.title.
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
