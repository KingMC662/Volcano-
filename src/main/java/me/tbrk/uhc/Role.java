package me.tbrk.uhc;

import org.bukkit.Material;

public enum Role {
    ENCHANTER("Enchanter", Material.ENCHANTING_TABLE, 1),
    MINER("Miner", Material.IRON_PICKAXE, 3),
    TRAPPER("Trapper", Material.COBWEB, 5),
    BOWWER("Bowwer", Material.BOW, 7);

    public final String display;
    public final Material icon;
    public final int slot;

    Role(String display, Material icon, int slot) {
        this.display = display;
        this.icon = icon;
        this.slot = slot;
    }

    public String key() {
        return name().toLowerCase();
    }

    public static Role parse(String s) {
        if (s == null) return null;
        for (Role r : values()) {
            if (r.name().equalsIgnoreCase(s)) return r;
        }
        return null;
    }

    public static Role bySlot(int slot) {
        for (Role r : values()) {
            if (r.slot == slot) return r;
        }
        return null;
    }
}
