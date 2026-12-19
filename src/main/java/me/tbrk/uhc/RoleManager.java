package me.tbrk.uhc;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

public final class RoleManager implements Listener {

    private static final int SELECTOR_SLOT = 4;

    public static final class RoleGui implements InventoryHolder {
        private Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final TBRKUHC plugin;
    private final NamespacedKey selectorKey;
    private final Map<UUID, Role> chosen = new HashMap<>();

    public RoleManager(TBRKUHC plugin) {
        this.plugin = plugin;
        this.selectorKey = new NamespacedKey(plugin, "role_selector");
    }

    // ---------- state ----------

    public Role get(UUID id) { return chosen.get(id); }
    public void set(UUID id, Role r) { chosen.put(id, r); }
    public void remove(UUID id) { chosen.remove(id); }
    public void clear() { chosen.clear(); }

    // ---------- kit ----------

    public List<ItemStack> kit(Role r) {
        List<ItemStack> out = new ArrayList<>();
        for (String s : plugin.getConfig().getStringList("roles." + r.key() + ".kit")) {
            String[] parts = s.split(":");
            Material m = Material.matchMaterial(parts[0].trim());
            if (m == null) continue;
            int amount = 1;
            if (parts.length > 1) {
                try {
                    amount = Math.max(1, Integer.parseInt(parts[1].trim()));
                } catch (NumberFormatException ignored) {
                }
            }
            out.add(new ItemStack(m, amount));
        }
        return out;
    }

    /** Beri kit sesuai role yang dipilih pemain. Kalau belum memilih, tidak dapat kit. */
    public void giveKit(Player p) {
        Role r = chosen.get(p.getUniqueId());
        if (r == null) {
            p.sendMessage(plugin.prefixed("<yellow>Kamu tidak memilih role, jadi tidak mendapat kit."));
            return;
        }
        for (ItemStack it : kit(r)) {
            p.getInventory().addItem(it).values()
                    .forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
        }
        p.sendMessage(plugin.prefixed("<green>Role <white>" + r.display + "<green>: kit diterima."));
    }

    // ---------- selector item ----------

    public ItemStack selector() {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        ItemMeta m = item.getItemMeta();
        m.displayName(plain("<yellow><bold>Pilih Role"));
        m.lore(List.of(plain("<gray>Klik kanan untuk memilih role")));
        m.getPersistentDataContainer().set(selectorKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(m);
        return item;
    }

    public boolean isSelector(ItemStack item) {
        if (item == null || item.getType() != Material.NETHER_STAR || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(selectorKey, PersistentDataType.BYTE);
    }

    public void giveSelector(Player p) {
        p.getInventory().setItem(SELECTOR_SLOT, selector());
    }

    public void removeSelector(Player p) {
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            if (isSelector(p.getInventory().getItem(i))) p.getInventory().setItem(i, null);
        }
    }

    // ---------- GUI ----------

    public void openGui(Player p) {
        RoleGui holder = new RoleGui();
        Inventory inv = Bukkit.createInventory(holder, 9, TBRKUHC.mm("<red><bold>Pilih Role"));
        holder.inv = inv;
        fill(inv, p);
        p.openInventory(inv);
    }

    private void fill(Inventory inv, Player p) {
        Role current = chosen.get(p.getUniqueId());

        ItemStack pane = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        ItemMeta pm = pane.getItemMeta();
        pm.displayName(Component.text(" "));
        pane.setItemMeta(pm);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pane);

        for (Role r : Role.values()) {
            ItemStack it = new ItemStack(r.icon);
            ItemMeta m = it.getItemMeta();
            m.displayName(plain("<yellow><bold>" + r.display));

            List<Component> lore = new ArrayList<>();
            lore.add(plain("<gray>Isi kit:"));
            for (ItemStack k : kit(r)) {
                lore.add(plain("<white>- " + k.getAmount() + "x " + pretty(k.getType())));
            }
            lore.add(Component.empty());
            boolean selected = r == current;
            lore.add(plain(selected ? "<green>✔ Dipilih" : "<yellow>Klik untuk memilih"));
            m.lore(lore);
            m.setEnchantmentGlintOverride(selected);
            m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            it.setItemMeta(m);
            inv.setItem(r.slot, it);
        }
    }

    private static Component plain(String mini) {
        return TBRKUHC.mm(mini).decoration(TextDecoration.ITALIC, false);
    }

    private static String pretty(Material m) {
        StringBuilder sb = new StringBuilder();
        for (String w : m.name().toLowerCase().split("_")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    // ---------- events ----------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;

        if (e.getInventory().getHolder() instanceof RoleGui gui) {
            e.setCancelled(true);
            if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
            Role r = Role.bySlot(e.getSlot());
            if (r == null) return;

            Game g = plugin.game();
            if (g.getPhase() != Game.Phase.LOBBY || !g.isParticipant(p.getUniqueId())) {
                p.closeInventory();
                plugin.err(p, "Role hanya bisa dipilih di lobby setelah /uhc join.");
                return;
            }
            chosen.put(p.getUniqueId(), r);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.2f);
            p.sendMessage(plugin.prefixed("<green>Role dipilih: <white>" + r.display));
            fill(gui.inv, p);
            return;
        }

        // item pemilih role tidak boleh dipindah di lobby
        if (plugin.game().getPhase() == Game.Phase.LOBBY && plugin.game().isParticipant(p.getUniqueId())) {
            boolean moving = isSelector(e.getCurrentItem()) || isSelector(e.getCursor());
            if (!moving && e.getClick() == ClickType.NUMBER_KEY) {
                moving = isSelector(p.getInventory().getItem(e.getHotbarButton()));
            }
            if (moving) e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof RoleGui) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isSelector(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isSelector(e.getItem())) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;

        Player p = e.getPlayer();
        Game g = plugin.game();
        if (g.getPhase() != Game.Phase.LOBBY || !g.isParticipant(p.getUniqueId())) {
            removeSelector(p);
            return;
        }
        openGui(p);
    }
}
