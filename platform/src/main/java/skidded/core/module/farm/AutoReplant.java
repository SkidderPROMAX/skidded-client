package skidded.core.module.farm;

import java.util.Set;
import skidded.core.config.Setting;
import skidded.core.math.BlockPos;
import skidded.core.module.BlockView;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Hotbar;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Replante à portée : un sol labouré ou de sable des âmes dont le bloc du dessus est vide reçoit un semis pris dans la barre d'objets
 * (blé, carotte, pomme de terre, betterave ; verrue du Nether sur le sable des âmes). Le module prend en main la case du semis, plante une
 * fois toutes les autoreplant.delay ticks, et rend la case d'origine quand il n'y a plus rien à planter.
 *
 * <p>shortcut : un sol sans semis correspondant dans la barre est ignoré (pas de recherche dans l'inventaire) ; l'eau et les rigoles ne sont
 * pas lues, seul le bloc au-dessus du sol compte.
 */
@Supported(from = "1.8.9")
public final class AutoReplant extends Module {
    private static final int IDLE_TICKS = 5;
    private Setting<Double> range;
    private Setting<Integer> delay;
    private final Hotbar hotbar = new Hotbar();
    private int wait;
    private int idle;

    public AutoReplant() {
        super(Category.FARM, "Replante les sols vides avec les semis de la barre d'objets", Capability.PLAYER, Capability.BLOCKS, Capability.INTERACT, Capability.SLOT);
    }

    @Override
    protected void init() {
        range = setting(Setting.decimal("autoreplant.range", 4.0, 1.0, 6.0));
        delay = setting(Setting.integer("autoreplant.delay", 2, 1, 20));
    }

    @Override
    protected void onEnable() {
        wait = 0;
        idle = 0;
    }

    @Override
    protected void onDisable() {
        PlayerView me = host().player();
        if (me != null) hotbar.restore(host(), me);
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (me == null) return;
        if (wait > 0) {
            wait--;
            return;
        }
        BlockPos soil = Crops.nearest(host(), me, range.get().doubleValue(), (pos, block) -> plantable(me, pos, block));
        if (soil == null) {
            if (hotbar.active() && ++idle >= IDLE_TICKS) {
                hotbar.restore(host(), me);
                idle = 0;
            }
            return;
        }
        idle = 0;
        Set<String> seeds = Crops.seeds(host().block(soil).id);
        int slot = seeds.contains(me.held().id) ? me.selectedSlot : Hotbar.find(me, id -> seeds.contains(id));
        if (slot != me.selectedSlot) {
            hotbar.select(host(), me, slot);   // un tick pour prendre la case, le suivant pour planter : le serveur a eu le temps de la connaître
            return;
        }
        host().useBlock(soil);
        wait = delay.get().intValue() - 1;
    }

    /** Un sol qui accepte un semis que la barre contient, avec du vide au-dessus. */
    private boolean plantable(PlayerView me, BlockPos pos, BlockView block) {
        Set<String> seeds = Crops.seeds(block.id);
        if (seeds == null || Hotbar.find(me, id -> seeds.contains(id)) < 0) return false;
        BlockView above = host().block(pos.offset(0, 1, 0));
        return above != null && above.isAir();
    }
}
