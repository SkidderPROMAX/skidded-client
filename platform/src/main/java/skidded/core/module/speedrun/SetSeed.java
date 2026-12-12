package skidded.core.module.speedrun;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Module;
import skidded.core.module.Supported;
import skidded.core.module.WorldWatch;
import skidded.core.net.ChatPacket;
import skidded.core.net.PacketEvent;

/**
 * Lit la graine du monde dans la réponse du serveur à /seed (ligne « Seed: [n] » depuis 1.13, « Seed: n » en 1.8.9) ou la prend à
 * la main avec « .seed ». La graine est rangée dans le gestionnaire, d'où BastionLocator la lit. Elle est oubliée quand on quitte la partie.
 *
 * <p>shortcut : seule la ligne entière « Seed: … » compte, donc un joueur qui écrit « [nom] Seed: 5 » ne la change pas ; un serveur
 * qui reformate le chat sans cette forme n'est pas lu (alors « .seed n »).
 */
@Supported(from = "1.8.9")
public final class SetSeed extends Module {
    private static final Pattern REPLY = Pattern.compile("Seed: \\[?(-?\\d{1,19})\\]?");
    private final WorldWatch watch = new WorldWatch();

    public SetSeed() {
        super(Category.SPEEDRUN, "Lit la graine dans la reponse de /seed et la partage avec les autres modules",
                Capability.CHAT_RECEIVE, Capability.COMMANDS, Capability.PRINT);
    }

    /** La graine que Minecraft tire d'un texte : le nombre lui-même, sinon le hachage Java du texte (comme l'écran de création de monde). */
    public static long parseSeed(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            return text.hashCode();
        }
    }

    @Override
    protected void init() {
        command("seed", "[nombre | texte | clear]", args -> {
            if (args.length == 0) {
                Long seed = manager().seed();
                print(seed == null ? "graine inconnue : tapez /seed, ou .seed <nombre>" : "graine : " + seed);
            } else if (args.length == 1 && args[0].equalsIgnoreCase("clear")) {
                manager().setSeed(null);
                print("graine oubliee");
            } else {
                store(parseSeed(String.join(" ", args)));
            }
        });
    }

    @Override
    protected void packet(PacketEvent event) {
        if (event.direction() != PacketEvent.Direction.INBOUND || !(event.packet() instanceof ChatPacket)) return;
        Matcher m = REPLY.matcher(((ChatPacket) event.packet()).text.trim());
        if (!m.matches()) return;
        try {
            store(Long.parseLong(m.group(1)));
        } catch (NumberFormatException tooBig) {
            // 19 chiffres qui dépassent un long : ce n'est pas une graine
        }
    }

    @Override
    protected void tick() {
        if (watch.left(host().inWorld())) manager().setSeed(null);
    }

    private void store(long seed) {
        manager().setSeed(Long.valueOf(seed));
        print("graine : " + seed);
    }
}
