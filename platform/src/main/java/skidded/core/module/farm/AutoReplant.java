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
 * Replants in range: tilled or soul-sand soil whose block above is empty gets a seed taken from the hotbar
 * (wheat, carrot, potato, beetroot; Nether wart on soul sand). The module takes the seed slot in hand, plants once
 * every autoreplant.delay ticks, and gives back the original slot when there is nothing left to plant.
 *
 * <p>shortcut: soil with no matching seed in the hotbar is ignored (no inventory search); water and irrigation channels are not
 * read, only the block above the soil counts.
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
            hotbar.select(host(), me, slot);   // one tick to take the slot, the next to plant: the server has had time to learn about it
            return;
        }
        host().useBlock(soil);
        wait = delay.get().intValue() - 1;
    }

    /** Soil that accepts a seed the hotbar contains, with empty space above. */
    private boolean plantable(PlayerView me, BlockPos pos, BlockView block) {
        Set<String> seeds = Crops.seeds(block.id);
        if (seeds == null || Hotbar.find(me, id -> seeds.contains(id)) < 0) return false;
        BlockView above = host().block(pos.offset(0, 1, 0));
        return above != null && above.isAir();
    }
}
