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
 * Reads the world seed from the server's reply to /seed ("Seed: [n]" line since 1.13, "Seed: n" in 1.8.9) or takes it by
 * hand with ".seed". The seed is stored in the manager, from where BastionLocator reads it. It is forgotten when leaving the game.
 *
 * <p>shortcut: only the whole line "Seed: ..." counts, so a player writing "[name] Seed: 5" does not change it; a server
 * that reformats the chat without this form is not read (then use ".seed n").
 */
@Supported(from = "1.8.9")
public final class SetSeed extends Module {
    private static final Pattern REPLY = Pattern.compile("Seed: \\[?(-?\\d{1,19})\\]?");
    private final WorldWatch watch = new WorldWatch();

    public SetSeed() {
        super(Category.SPEEDRUN, "Lit la graine dans la reponse de /seed et la partage avec les autres modules",
                Capability.CHAT_RECEIVE, Capability.COMMANDS, Capability.PRINT);
    }

    /** The seed Minecraft derives from a text: the number itself, otherwise the Java hash of the text (like the world creation screen). */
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
            // 19 digits that overflow a long: not a seed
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
