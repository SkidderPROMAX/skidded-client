package skidded.core.module.speedrun;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import skidded.core.config.Setting;
import skidded.core.math.MathUtil;
import skidded.core.module.Capability;
import skidded.core.module.Category;
import skidded.core.module.Dimension;
import skidded.core.module.McVersion;
import skidded.core.module.Module;
import skidded.core.module.PlayerView;
import skidded.core.module.Supported;

/**
 * Calcule, depuis la graine, où le jeu tente de placer un bastion ou une forteresse du Nether. Bastions et forteresses partagent la
 * même grille : une région de 27x27 chunks porte au plus une tentative, décalée de 0 à 22 chunks sur chaque axe par un tirage
 * seedé (graine du monde, région, sel 30084232). Un second tirage décide du type : 3 chances sur 5 de bastion, 2 sur 5 de forteresse.
 *
 * <p>Vérifié contre le jeu (bytecode de 1.16.5, 1.20.4 et 1.21.11, et exécution de WorldgenRandom de 1.16.1, 1.16.5, 1.20.4 et
 * 1.21.11 sur 30 régions) : position identique partout ; le tirage du type diffère. Jusqu'en 1.17 c'est le troisième tirage du
 * générateur de région ; dès 1.18.2 (ensembles de structures pondérés) le générateur est reseedé sur le chunk de départ. Ce module
 * suit la règle de la version qui tourne ; seules les versions de la matrice ont été confrontées au jeu.
 *
 * <p>shortcut : le biome n'est pas lu. Un chunk candidat peut ne rien porter (un bastion ne naît pas dans les deltas de basalte ;
 * dès 1.18.2 le jeu y met alors une forteresse), et la position donnée est le coin du chunk de départ, le bastion s'étend autour.
 */
@Supported(from = "1.16.1")
public final class BastionLocator extends Module {
    public static final int SPACING = 27;
    public static final int SEPARATION = 4;
    public static final int SALT = 30084232;
    /** Première version où le type se tire par le générateur reseedé sur le chunk. */
    private static final McVersion CHUNK_ROLL_SINCE = McVersion.parse("1.18.2");
    private static final int REGION_RADIUS = 3;

    /** Un chunk où le jeu tente de placer la structure. */
    public static final class Candidate {
        public final int chunkX;
        public final int chunkZ;
        public final boolean bastion;

        Candidate(int chunkX, int chunkZ, boolean bastion) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.bastion = bastion;
        }

        /** Coin nord-ouest du chunk, coordonnées du Nether. */
        public int blockX() {
            return chunkX * 16;
        }

        public int blockZ() {
            return chunkZ * 16;
        }

        double distanceTo(double x, double z) {
            return Math.hypot(chunkX * 16 + 8 - x, chunkZ * 16 + 8 - z);
        }
    }

    private Setting<Integer> count;
    private Setting<Boolean> fortresses;

    public BastionLocator() {
        super(Category.SPEEDRUN, "Donne les bastions (et forteresses) candidats les plus proches, d'apres la graine",
                Capability.PLAYER, Capability.PRINT, Capability.COMMANDS);
    }

    /** La tentative de la région (regionX, regionZ). chunkRoll : règle de 1.18.2 et après ; sinon règle de 1.16 à 1.17. */
    public static Candidate candidate(long seed, int regionX, int regionZ, boolean chunkRoll) {
        Random r = new Random((long) regionX * 341873128712L + (long) regionZ * 132897987541L + seed + SALT);
        int cx = regionX * SPACING + r.nextInt(SPACING - SEPARATION);
        int cz = regionZ * SPACING + r.nextInt(SPACING - SEPARATION);
        int roll;
        if (chunkRoll) {
            Random s = new Random(seed);
            long a = s.nextLong();
            long b = s.nextLong();
            s.setSeed((long) cx * a ^ (long) cz * b ^ seed);
            roll = s.nextInt(5);
        } else {
            roll = r.nextInt(5);
        }
        return new Candidate(cx, cz, roll >= 2);
    }

    /** Les tentatives des régions voisines de (x, z), coordonnées du Nether, de la plus proche à la plus lointaine. */
    public static List<Candidate> nearest(long seed, double x, double z, boolean chunkRoll, boolean withFortresses) {
        int regionX = Math.floorDiv(MathUtil.floor(x / 16), SPACING);
        int regionZ = Math.floorDiv(MathUtil.floor(z / 16), SPACING);
        List<Candidate> list = new ArrayList<Candidate>();
        for (int rx = regionX - REGION_RADIUS; rx <= regionX + REGION_RADIUS; rx++) {
            for (int rz = regionZ - REGION_RADIUS; rz <= regionZ + REGION_RADIUS; rz++) {
                Candidate c = candidate(seed, rx, rz, chunkRoll);
                if (c.bastion || withFortresses) list.add(c);
            }
        }
        final double px = x;
        final double pz = z;
        Collections.sort(list, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return Double.compare(a.distanceTo(px, pz), b.distanceTo(px, pz));
            }
        });
        return list;
    }

    @Override
    protected void init() {
        count = setting(Setting.integer("bastionlocator.count", 3, 1, 10));
        fortresses = setting(Setting.bool("bastionlocator.fortresses", false));
        command("bastion", "", args -> locate());
    }

    private void locate() {
        Long seed = manager().seed();
        PlayerView me = host().player();
        if (seed == null) {
            print("graine inconnue : tapez /seed (SetSeed la lit), ou .seed <nombre>");
            return;
        }
        if (me == null || (me.dimension != Dimension.NETHER && me.dimension != Dimension.OVERWORLD)) {
            print("a utiliser en partie, dans le Nether ou l'Overworld");
            return;
        }
        double scale = me.dimension == Dimension.NETHER ? 1.0 : 0.125;
        double x = me.pos.x * scale;
        double z = me.pos.z * scale;
        boolean chunkRoll = manager().version().compareTo(CHUNK_ROLL_SINCE) >= 0;
        List<Candidate> list = nearest(seed.longValue(), x, z, chunkRoll, fortresses.get().booleanValue());
        for (int i = 0; i < Math.min(count.get().intValue(), list.size()); i++) {
            Candidate c = list.get(i);
            print((c.bastion ? "bastion" : "forteresse") + " nether x=" + c.blockX() + " z=" + c.blockZ() + " (overworld x=" + c.blockX() * 8 + " z=" + c.blockZ() * 8
                    + "), a " + Math.round(c.distanceTo(x, z)) + " blocs");
        }
        print("graine " + seed + " : candidats, biome non verifie");
    }
}
