package me.tbrk.uhc;

import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Gunung berapi versi es: lereng dari blue ice, packed ice, dan salju,
 * dengan kawah berisi AIR (bukan lava) yang bercahaya dari sea lantern.
 * Dibangun di titik (0,0) world, dikerjakan bertahap per tick supaya server tidak lag.
 */
public final class VolcanoBuilder {

    public static final int RADIUS = 28;

    private static final int CRATER = 7;   // radius kawah
    private static final int RIM = 26;     // tinggi bibir kawah dari dasar
    private static final int FLOOR = 14;   // tinggi dasar kawah
    private static final int WATER = 22;   // tinggi permukaan air di kawah
    private static final int CLEAR = 36;   // tinggi ruang yang dibersihkan

    private VolcanoBuilder() {}

    public static void build(TBRKUHC plugin, World w, Runnable done) {
        int y0 = w.getHighestBlockYAt(0, 0, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;

        List<int[]> cols = new ArrayList<>();
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                if (x * x + z * z <= RADIUS * RADIUS) cols.add(new int[]{x, z});
            }
        }
        Iterator<int[]> it = cols.iterator();

        new BukkitRunnable() {
            @Override
            public void run() {
                int n = 0;
                while (it.hasNext() && n < 60) {
                    int[] c = it.next();
                    column(w, y0, c[0], c[1]);
                    n++;
                }
                if (!it.hasNext()) {
                    cancel();
                    done.run();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private static void column(World w, int y0, int x, int z) {
        double d = Math.sqrt(x * x + z * z);
        boolean crater = d < CRATER;

        int h;
        if (crater) {
            h = FLOOR;
        } else {
            double t = Math.max(0.0, 1.0 - (d - CRATER) / (RADIUS - CRATER));
            h = (int) Math.round(RIM * Math.pow(t, 1.3));
            if (d > CRATER + 3 && d < RADIUS - 2) {
                h += Math.floorMod(x * 73856093 ^ z * 19349663, 3) - 1;
            }
            h = Math.max(h, 0);
        }
        int top = y0 + h;

        // tumpuan sampai dasar (kalau di atas air atau lembah)
        int ground = w.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR);
        for (int y = Math.max(ground + 1, y0 - 40); y < y0 - 2; y++) {
            w.getBlockAt(x, y, z).setType(Material.PACKED_ICE, false);
        }

        for (int y = y0 - 2; y <= top; y++) {
            w.getBlockAt(x, y, z).setType(material(y, top, h, x, z, crater), false);
        }

        int airFrom = top + 1;
        if (crater) {
            for (int y = top + 1; y <= y0 + WATER; y++) {
                w.getBlockAt(x, y, z).setType(Material.WATER, false);
            }
            airFrom = y0 + WATER + 1;
        }
        for (int y = airFrom; y <= y0 + CLEAR; y++) {
            w.getBlockAt(x, y, z).setType(Material.AIR, false);
        }
    }

    private static Material material(int y, int top, int h, int x, int z, boolean crater) {
        if (crater) {
            if (y == top) {
                boolean lantern = (x == 0 && z == 0)
                        || (Math.abs(x) == 3 && z == 0)
                        || (x == 0 && Math.abs(z) == 3);
                return lantern ? Material.SEA_LANTERN : Material.BLUE_ICE;
            }
            return Material.PACKED_ICE;
        }
        if (top - y > 2) return Material.PACKED_ICE;

        double frac = h / (double) RIM;
        boolean streak = streak(x, z);
        if (frac > 0.7) return Material.BLUE_ICE;
        if (frac > 0.3) return streak ? Material.BLUE_ICE : Material.PACKED_ICE;
        return streak ? Material.PACKED_ICE : Material.SNOW_BLOCK;
    }

    /** Garis es biru yang turun dari bibir kawah, seperti air beku. */
    private static boolean streak(int x, int z) {
        double a = (Math.atan2(z, x) + Math.PI) / (2 * Math.PI) * 12;
        return (a - Math.floor(a)) < 0.14;
    }
}
