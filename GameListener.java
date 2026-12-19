package me.tbrk.uhc;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.UUID;

public final class GameListener implements Listener {

    private final TBRKUHC plugin;
    private final Game game;

    public GameListener(TBRKUHC plugin) {
        this.plugin = plugin;
        this.game = plugin.game();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        game.handleJoin(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        game.handleQuit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        UUID id = victim.getUniqueId();
        if (game.getPhase() != Game.Phase.RUNNING || !game.isAlive(id)) return;

        Player killer = victim.getKiller();
        Location loc = victim.getLocation();

        if (plugin.getConfig().getBoolean("golden-head.drop-on-death", true)) {
            e.getDrops().add(GoldenHead.create(plugin, 1));
        }

        String v = TBRKUHC.esc(victim.getName());
        e.deathMessage(TBRKUHC.mm(killer != null
                ? "<red>" + v + " <gray>dibunuh oleh <red>" + TBRKUHC.esc(killer.getName())
                : "<red>" + v + " <gray>mati"));

        game.handleDeath(victim, killer, loc);

        // respawn otomatis supaya langsung jadi spectator
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (victim.isOnline() && victim.isDead()) victim.spigot().respawn();
        });
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (!game.isDeadParticipant(id)) return;
        Location l = game.deathLoc(id);
        if (l != null) e.setRespawnLocation(l);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && game.isDeadParticipant(id)) p.setGameMode(GameMode.SPECTATOR);
        }, 1L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent e) {
        if (plugin.getConfig().getBoolean("natural-regen", true)) return;
        if (!(e.getEntity() instanceof Player p)) return;
        if (game.getPhase() != Game.Phase.RUNNING || !game.isParticipant(p.getUniqueId())) return;
        EntityRegainHealthEvent.RegainReason r = e.getRegainReason();
        if (r == EntityRegainHealthEvent.RegainReason.SATIATED || r == EntityRegainHealthEvent.RegainReason.REGEN) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (e.getDamager() instanceof Player a) {
            attacker = a;
        } else if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player a2) {
            attacker = a2;
        }
        if (attacker == null || attacker.equals(victim)) return;
        if (!game.isParticipant(victim.getUniqueId())) return;

        if (game.getPhase() != Game.Phase.RUNNING || game.isGrace()) {
            e.setCancelled(true);
            return;
        }
        if (game.sameTeam(victim.getUniqueId(), attacker.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (!game.isParticipant(p.getUniqueId())) return;
        Game.Phase ph = game.getPhase();
        if (ph != Game.Phase.RUNNING || game.isPaused()) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (!game.isParticipant(p.getUniqueId())) return;
        if (game.getPhase() != Game.Phase.RUNNING || game.isPaused()) e.setCancelled(true);
    }

    private boolean inLobbyArea(Player p, Location at) {
        if (p.hasPermission("uhc.admin")) return false;
        Game.Phase ph = game.getPhase();
        if (ph != Game.Phase.LOBBY && ph != Game.Phase.ENDING) return false;
        Location lobby = game.lobby();
        if (lobby.getWorld() == null || !lobby.getWorld().equals(at.getWorld())) return false;
        double dx = lobby.getX() - at.getX();
        double dz = lobby.getZ() - at.getZ();
        return dx * dx + dz * dz <= 30 * 30;
    }

    @EventHandler(ignoreCancelled = true)
    public void onLobbyBreak(BlockBreakEvent e) {
        if (inLobbyArea(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLobbyPlace(BlockPlaceEvent e) {
        if (inLobbyArea(e.getPlayer(), e.getBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPausedBreak(BlockBreakEvent e) {
        if (game.isPaused() && game.isParticipant(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPausedPlace(BlockPlaceEvent e) {
        if (game.isPaused() && game.isParticipant(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }
}
