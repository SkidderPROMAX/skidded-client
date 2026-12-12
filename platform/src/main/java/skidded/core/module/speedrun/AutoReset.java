package skidded.core.module.speedrun;

import skidded.core.config.Setting;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;
import skidded.core.module.WorldWatch;

/**
 * Quitte la partie et revient à l'écran titre, pour recommencer une run : sur la commande « .reset » (avec un décompte qu'on peut
 * annuler), après un temps passé en partie, ou quand la vie passe sous un seuil. Les trois déclencheurs sont indépendants.
 *
 * <p>shortcut : le module ne crée pas le monde suivant (l'hôte sait quitter, pas créer) ; il ne lit ni biome ni structure, donc
 * pas de « reset si le spawn est mauvais ». Le temps en partie se compte en ticks du jeu, il ne tient pas compte des à-coups du serveur.
 */
@Supported(from = "1.8.9")
public final class AutoReset extends Module {
    private final WorldWatch watch = new WorldWatch();
    private Setting<Integer> delay;
    private Setting<Integer> timer;
    private Setting<Integer> health;
    private int worldTicks;
    private int countdown = -1;
    private boolean leaving;

    public AutoReset() {
        super(Category.SPEEDRUN, "Quitte la partie sur .reset, apres un temps, ou si la vie est basse", Capability.RESET, Capability.PLAYER, Capability.COMMANDS, Capability.PRINT);
    }

    @Override
    protected void init() {
        delay = setting(Setting.integer("autoreset.delay", 3, 0, 60));
        timer = setting(Setting.integer("autoreset.timer", 0, 0, 3600));
        health = setting(Setting.integer("autoreset.health", 0, 0, 20));
        command("reset", "[secondes | cancel]", args -> {
            if (args.length > 0 && args[0].equalsIgnoreCase("cancel")) {
                countdown = -1;
                print("reset annule");
                return;
            }
            int seconds = delay.get().intValue();
            if (args.length > 0) {
                try {
                    seconds = Math.max(0, Math.min(60, Integer.parseInt(args[0])));
                } catch (NumberFormatException e) {
                    print("usage : .reset [secondes | cancel]");
                    return;
                }
            }
            countdown = seconds * 20;
            print(seconds == 0 ? "reset" : "reset dans " + seconds + " s (.reset cancel pour annuler)");
        });
    }

    @Override
    protected void onEnable() {
        worldTicks = 0;
        countdown = -1;
        leaving = false;
    }

    @Override
    protected void tick() {
        PlayerView me = host().player();
        if (watch.left(me != null)) worldTicks = 0;
        if (me == null) {
            leaving = false;
            countdown = -1;
            return;
        }
        if (leaving) return;
        worldTicks++;
        if (countdown > 0 && --countdown > 0 && countdown % 20 == 0) print("reset dans " + countdown / 20 + " s");
        if (countdown == 0) {
            leave("decompte");
            return;
        }
        if (timer.get().intValue() > 0 && worldTicks >= timer.get().intValue() * 20) leave("minuteur");
        else if (health.get().intValue() > 0 && me.health <= health.get().intValue()) leave("vie basse");
    }

    private void leave(String why) {
        leaving = true;
        countdown = -1;
        worldTicks = 0;
        print("sortie de la partie (" + why + ")");
        host().resetWorld();
    }
}
