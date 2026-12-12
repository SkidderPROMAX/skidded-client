package skidded.core.module.farm;

import skidded.core.config.Setting;
import skidded.core.math.BlockPos;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Harvests ripe crops in range, one every autofarm.delay ticks, the one nearest to the eye first. The player does not move:
 * they stand in the middle of the field, or walk through it themselves. Does not replant (that is AutoReplant).
 *
 * <p>shortcut: only the age-based crops of {@link Crops} (wheat, carrots, potatoes, beetroots, warts); they break in
 * one go, a single break call per block is enough. No pathfinding.
 */
@Supported(from = "1.8.9")
public final class AutoFarm extends Module {
    private Setting<Double> range;
    private Setting<Integer> delay;
    private int wait;

    public AutoFarm() {
        super(Category.FARM, "Recolte les cultures mures a portee, sans se deplacer", Capability.PLAYER, Capability.BLOCKS, Capability.INTERACT);
    }

    @Override
    protected void init() {
        range = setting(Setting.decimal("autofarm.range", 4.0, 1.0, 6.0));
        delay = setting(Setting.integer("autofarm.delay", 2, 1, 20));
    }

    @Override
    protected void onEnable() {
        wait = 0;
    }

    @Override
    protected void tick() {
        if (wait > 0) {
            wait--;
            return;
        }
        PlayerView me = host().player();
        if (me == null) return;
        BlockPos crop = Crops.nearest(host(), me, range.get().doubleValue(), (pos, block) -> Crops.ripe(block));
        if (crop == null) return;
        host().breakBlock(crop);
        wait = delay.get().intValue() - 1;
    }
}
