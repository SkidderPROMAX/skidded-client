package skidded.core.module;

import java.util.ArrayList;
import java.util.List;
import skidded.core.module.cosmetics.Cosmetics;
import skidded.core.module.farm.AutoBreed;
import skidded.core.module.farm.AutoEat;
import skidded.core.module.farm.AutoFarm;
import skidded.core.module.farm.AutoFish;
import skidded.core.module.farm.AutoReplant;
import skidded.core.module.farm.AutoShear;
import skidded.core.module.farm.AutoTool;
import skidded.core.module.farm.ChestOrganizer;
import skidded.core.module.farm.ShulkerUnload;
import skidded.core.module.farm.XpFarmLoop;
import skidded.core.module.misc.DiscordPresence;
import skidded.core.module.misc.ModuleList;
import skidded.core.module.pvp.AimAssist;
import skidded.core.module.pvp.AutoClicker;
import skidded.core.module.pvp.BlockHit;
import skidded.core.module.pvp.CritAura;
import skidded.core.module.pvp.HitSelect;
import skidded.core.module.pvp.LagCompensation;
import skidded.core.module.pvp.Reach;
import skidded.core.module.pvp.STap;
import skidded.core.module.pvp.SwordBlock;
import skidded.core.module.pvp.Velocity;
import skidded.core.module.pvp.WTap;
import skidded.core.module.speedrun.AutoReset;
import skidded.core.module.speedrun.BastionLocator;
import skidded.core.module.speedrun.PearlPhase;
import skidded.core.module.speedrun.PortalCalculator;
import skidded.core.module.speedrun.SetSeed;
import skidded.core.module.speedrun.StrongholdFinder;

/** The client's module list: every module written in the core is added here, with its range declared by @Supported. */
public final class Modules {
    private Modules() {
    }

    public static List<Module> create() {
        List<Module> modules = new ArrayList<Module>();
        modules.add(new SetSeed());
        modules.add(new StrongholdFinder());
        modules.add(new BastionLocator());
        modules.add(new PortalCalculator());
        modules.add(new PearlPhase());
        modules.add(new AutoReset());
        modules.add(new LagCompensation());
        modules.add(new Reach());
        modules.add(new Velocity());
        modules.add(new AutoClicker());
        modules.add(new CritAura());
        modules.add(new HitSelect());
        modules.add(new WTap());
        modules.add(new STap());
        modules.add(new BlockHit());
        modules.add(new SwordBlock());
        modules.add(new AimAssist());
        modules.add(new AutoFarm());
        modules.add(new AutoReplant());
        modules.add(new AutoTool());
        modules.add(new AutoEat());
        modules.add(new AutoFish());
        modules.add(new AutoBreed());
        modules.add(new AutoShear());
        modules.add(new ChestOrganizer());
        modules.add(new ShulkerUnload());
        modules.add(new XpFarmLoop());
        modules.add(new Cosmetics());
        modules.add(new DiscordPresence());
        modules.add(new ModuleList());
        return modules;
    }
}
