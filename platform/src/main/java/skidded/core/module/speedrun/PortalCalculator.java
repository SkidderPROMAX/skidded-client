package skidded.core.module.speedrun;

import skidded.core.math.MathUtil;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Dimension;
import skidded.core.module.McVersion;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Converts coordinates between the Overworld and the Nether (scale 8) and states the radius in which the game looks for an existing portal
 * before creating one. Radius read from the game bytecode: 128 blocks both ways in 1.8.9 and 1.16.1; since 1.16.2, 16
 * blocks toward the Nether and 128 toward the Overworld (checked in 1.16.5, 1.20.4 and 1.21.11).
 *
 * <p>shortcut: the destination is capped at 29,999,872 blocks (default border), not at the world's actual border.
 */
@Supported(from = "1.8.9")
public final class PortalCalculator extends Module {
    public static final double LIMIT = 29999872.0;
    private static final McVersion NARROW_NETHER_SEARCH_SINCE = McVersion.parse("1.16.2");

    public PortalCalculator() {
        super(Category.SPEEDRUN, "Converts between Overworld and Nether (x8) and gives the portal search radius", Capability.PLAYER, Capability.PRINT, Capability.COMMANDS);
    }

    /** Arrival coordinate in the Nether for an Overworld coordinate. */
    public static double toNether(double overworld) {
        return MathUtil.clamp(overworld / 8.0, -LIMIT, LIMIT);
    }

    /** Arrival coordinate in the Overworld for a Nether coordinate. */
    public static double toOverworld(double nether) {
        return MathUtil.clamp(nether * 8.0, -LIMIT, LIMIT);
    }

    /** Radius (in blocks, around the arrival point) where the game looks for a portal before creating one. */
    public static int searchRadius(McVersion version, boolean toNether) {
        return toNether && version.isAtLeast(NARROW_NETHER_SEARCH_SINCE) ? 16 : 128;
    }

    @Override
    protected void init() {
        command("portal", "[x z]", args -> {
            PlayerView me = host().player();
            Dimension from = me == null ? Dimension.OVERWORLD : me.dimension;
            double x;
            double z;
            if (args.length == 2) {
                try {
                    x = Double.parseDouble(args[0]);
                    z = Double.parseDouble(args[1]);
                } catch (NumberFormatException e) {
                    print("usage: .portal [x z]");
                    return;
                }
                if (!Double.isFinite(x) || !Double.isFinite(z)) {   // parseDouble accepts "NaN" and "Infinity"
                    print("usage: .portal [x z]");
                    return;
                }
            } else if (args.length == 0 && me != null) {
                x = me.pos.x;
                z = me.pos.z;
            } else {
                print("usage: .portal [x z]  (without arguments, you must be in game)");
                return;
            }
            if (from != Dimension.OVERWORLD && from != Dimension.NETHER) {
                print("use in the Overworld or the Nether");
                return;
            }
            boolean toNether = from == Dimension.OVERWORLD;
            double tx = toNether ? toNether(x) : toOverworld(x);
            double tz = toNether ? toNether(z) : toOverworld(z);
            print((toNether ? "overworld" : "nether") + " (" + MathUtil.floor(x) + ", " + MathUtil.floor(z) + ") -> " + (toNether ? "nether" : "overworld")
                    + " (" + MathUtil.floor(tx) + ", " + MathUtil.floor(tz) + ")");
            print("existing portal searched within +-" + searchRadius(manager().version(), toNether) + " blocks of the arrival, otherwise the game creates one");
        });
    }
}
