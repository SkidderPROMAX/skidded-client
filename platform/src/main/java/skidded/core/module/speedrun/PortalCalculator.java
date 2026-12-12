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
 * Convertit des coordonnées entre l'Overworld et le Nether (échelle 8) et dit dans quel rayon le jeu cherche un portail existant
 * avant d'en créer un. Rayon relevé dans le bytecode du jeu : 128 blocs dans les deux sens en 1.8.9 et 1.16.1 ; depuis 1.16.2, 16
 * blocs vers le Nether et 128 vers l'Overworld (vérifié en 1.16.5, 1.20.4 et 1.21.11).
 *
 * <p>shortcut : la destination est bornée à 29 999 872 blocs (bordure par défaut), pas à la bordure réelle du monde.
 */
@Supported(from = "1.8.9")
public final class PortalCalculator extends Module {
    public static final double LIMIT = 29999872.0;
    private static final McVersion NARROW_NETHER_SEARCH_SINCE = McVersion.parse("1.16.2");

    public PortalCalculator() {
        super(Category.SPEEDRUN, "Convertit Overworld et Nether (x8) et donne le rayon de recherche du portail", Capability.PLAYER, Capability.PRINT, Capability.COMMANDS);
    }

    /** Coordonnée d'arrivée dans le Nether pour une coordonnée de l'Overworld. */
    public static double toNether(double overworld) {
        return MathUtil.clamp(overworld / 8.0, -LIMIT, LIMIT);
    }

    /** Coordonnée d'arrivée dans l'Overworld pour une coordonnée du Nether. */
    public static double toOverworld(double nether) {
        return MathUtil.clamp(nether * 8.0, -LIMIT, LIMIT);
    }

    /** Rayon (en blocs, autour du point d'arrivée) où le jeu cherche un portail avant d'en créer un. */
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
                    print("usage : .portal [x z]");
                    return;
                }
            } else if (args.length == 0 && me != null) {
                x = me.pos.x;
                z = me.pos.z;
            } else {
                print("usage : .portal [x z]  (sans argument, il faut etre en partie)");
                return;
            }
            if (from != Dimension.OVERWORLD && from != Dimension.NETHER) {
                print("a utiliser dans l'Overworld ou le Nether");
                return;
            }
            boolean toNether = from == Dimension.OVERWORLD;
            double tx = toNether ? toNether(x) : toOverworld(x);
            double tz = toNether ? toNether(z) : toOverworld(z);
            print((toNether ? "overworld" : "nether") + " (" + MathUtil.floor(x) + ", " + MathUtil.floor(z) + ") -> " + (toNether ? "nether" : "overworld")
                    + " (" + MathUtil.floor(tx) + ", " + MathUtil.floor(tz) + ")");
            print("portail existant cherche a +-" + searchRadius(manager().version(), toNether) + " blocs de l'arrivee, sinon le jeu en cree un");
        });
    }
}
