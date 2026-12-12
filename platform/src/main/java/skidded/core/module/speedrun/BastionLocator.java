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
 * Computes, from the seed, where the game attempts to place a bastion or a Nether fortress. Bastions and fortresses share the
 * same grid: a 27x27 chunk region holds at most one attempt, offset by 0 to 22 chunks on each axis by a
 * seeded draw (world seed, region, salt 30084232). A second draw decides the type: 3 chances in 5 of bastion, 2 in 5 of fortress.
 *
 * <p>Checked against the game (bytecode of 1.16.5, 1.20.4 and 1.21.11, and execution of WorldgenRandom of 1.16.1, 1.16.5, 1.20.4 and
 * 1.21.11 on 30 regions): position identical everywhere; the type draw differs. Up to 1.17 it is the third draw of the
 * region generator; from 1.18.2 (weighted structure sets) the generator is reseeded on the start chunk. This module
 * follows the rule of the running version; only the versions of the matrix were checked against the game.
 *
 * <p>shortcut: the biome is not read. A candidate chunk may hold nothing (a bastion does not spawn in basalt deltas;
 * from 1.18.2 the game then places a fortress there), and the given position is the corner of the start chunk, the bastion extends around it.
 */
@Supported(from = "1.16.1")
public final class BastionLocator extends Module {
    public static final int SPACING = 27;
    public static final int SEPARATION = 4;
    public static final int SALT = 30084232;
    /** First version where the type is drawn by the generator reseeded on the chunk. */
    private static final McVersion CHUNK_ROLL_SINCE = McVersion.parse("1.18.2");
    private static final int REGION_RADIUS = 3;

    /** A chunk where the game attempts to place the structure. */
    public static final class Candidate {
        public final int chunkX;
        public final int chunkZ;
        public final boolean bastion;

        Candidate(int chunkX, int chunkZ, boolean bastion) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.bastion = bastion;
        }

        /** North-west corner of the chunk, Nether coordinates. */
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

    /** The attempt of region (regionX, regionZ). chunkRoll: rule of 1.18.2 and later; otherwise rule of 1.16 to 1.17. */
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

    /** The attempts of the regions neighbouring (x, z), Nether coordinates, from nearest to farthest. */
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
