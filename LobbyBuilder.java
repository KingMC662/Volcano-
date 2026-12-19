package me.tbrk.uhc;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

/** Membangun lobby bulat bertema merah-putih di sekitar posisi admin. */
public final class LobbyBuilder {

    private LobbyBuilder() {}

    /**
     * @param origin posisi admin; lantai dibuat satu blok di bawah kakinya
     * @param r      radius lobby
     * @return titik spawn lobby (tengah lantai)
     */
    public static Location build(Location origin, int r) {
        World w = origin.getWorld();
        int cx = origin.getBlockX();
        int cz = origin.getBlockZ();
        int y0 = origin.getBlockY() - 1;

        // lantai, fondasi, dan bersihkan ruang di atasnya
        for (int dx = -r - 1; dx <= r + 1; dx++) {
            for (int dz = -r - 1; dz <= r + 1; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > r + 0.5) continue;
                w.getBlockAt(cx + dx, y0, cz + dz).setType(floor(dx, dz, d, r), false);
                w.getBlockAt(cx + dx, y0 - 1, cz + dz).setType(Material.POLISHED_BLACKSTONE, false);
                for (int h = 1; h <= 8; h++) {
                    w.getBlockAt(cx + dx, y0 + h, cz + dz).setType(Material.AIR, false);
                }
            }
        }

        // pilar quartz dengan lampu di keempat sudut
        int p = r - 5;
        int[][] pillars = {{p, p}, {p, -p}, {-p, p}, {-p, -p}};
        for (int[] pos : pillars) {
            for (int h = 1; h <= 5; h++) {
                w.getBlockAt(cx + pos[0], y0 + h, cz + pos[1]).setType(Material.QUARTZ_PILLAR, false);
            }
            w.getBlockAt(cx + pos[0], y0 + 6, cz + pos[1]).setType(Material.SEA_LANTERN, false);
        }

        // pagar kaca merah di tepi (dengan physics supaya panel saling menyambung)
        for (int dx = -r - 1; dx <= r + 1; dx++) {
            for (int dz = -r - 1; dz <= r + 1; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > r - 0.5 && d <= r + 0.5) {
                    w.getBlockAt(cx + dx, y0 + 1, cz + dz).setType(Material.RED_STAINED_GLASS_PANE, true);
                    w.getBlockAt(cx + dx, y0 + 2, cz + dz).setType(Material.RED_STAINED_GLASS_PANE, true);
                }
            }
        }

        return new Location(w, cx + 0.5, y0 + 1, cz + 0.5, origin.getYaw(), 0f);
    }

    private static Material floor(int dx, int dz, double d, int r) {
        if (d <= 2.5) return Material.RED_CONCRETE;
        if (d <= 3.5) return Material.WHITE_CONCRETE;
        if (d > r - 1.5) return Material.RED_CONCRETE;
        if ((Math.abs(dx) == 6 && dz == 0) || (dx == 0 && Math.abs(dz) == 6)) return Material.SEA_LANTERN;
        return ((dx + dz) & 1) == 0 ? Material.WHITE_CONCRETE : Material.LIGHT_GRAY_CONCRETE;
    }
}
