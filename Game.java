package me.tbrk.uhc;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.*;

public final class Game {

    public enum Phase { LOBBY, STARTING, RUNNING, ENDING }

    private static final Set<Material> UNSAFE = EnumSet.of(
            Material.CACTUS, Material.MAGMA_BLOCK, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.SWEET_BERRY_BUSH, Material.POWDER_SNOW);

    private final TBRKUHC plugin;
    private final Random random = new Random();

    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> admins = new HashSet<>();
    private final Set<UUID> spectators = new HashSet<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, Location> deathLocs = new HashMap<>();

    private Phase phase = Phase.LOBBY;
    private int elapsed;
    private boolean shrinking;
    private boolean deathmatch;
    private boolean graceDone;
    private boolean paused;
    private final Set<UUID> frozen = new HashSet<>();
    private BukkitTask tickTask, startTask, endTask;

    public Game(TBRKUHC plugin) {
        this.plugin = plugin;
    }

    private FileConfiguration cfg() { return plugin.getConfig(); }

    private int mins(String key) { return Math.max(1, cfg().getInt(key, 1)); }

    // ---------- accessors ----------

    public Phase getPhase() { return phase; }
    public int getElapsed() { return elapsed; }
    public boolean isRunning() { return phase == Phase.RUNNING; }
    public boolean isPaused() { return paused; }
    public boolean isFrozen(UUID id) { return frozen.contains(id); }
    public boolean isTeamMode() { return "team".equalsIgnoreCase(cfg().getString("mode", "team")); }
    public boolean isParticipant(UUID id) { return participants.contains(id); }
    public boolean isAlive(UUID id) { return alive.contains(id); }
    public boolean isAdmin(UUID id) { return admins.contains(id); }
    public Set<UUID> participants() { return Collections.unmodifiableSet(participants); }
    public int kills(UUID id) { return kills.getOrDefault(id, 0); }
    public String name(UUID id) { return names.getOrDefault(id, "?"); }
    public Location deathLoc(UUID id) { return deathLocs.get(id); }
    public int aliveCount() { return alive.size(); }

    public boolean isDeadParticipant(UUID id) {
        return (phase == Phase.RUNNING || phase == Phase.ENDING) && participants.contains(id) && !alive.contains(id);
    }

    public boolean isGrace() {
        return phase == Phase.RUNNING && elapsed < mins("times.grace") * 60;
    }

    public boolean isDeathmatch() { return deathmatch; }

    public int deathmatchRemaining() {
        return Math.max(0, mins("times.deathmatch") * 60 - elapsed);
    }

    public int graceRemaining() {
        return Math.max(0, mins("times.grace") * 60 - elapsed);
    }

    public boolean showsBoard(UUID id) {
        return participants.contains(id) || admins.contains(id) || spectators.contains(id);
    }

    public World gameWorld() { return Bukkit.getWorld(cfg().getString("world", "world")); }

    public Location lobby() {
        ConfigurationSection s = cfg().getConfigurationSection("lobby");
        if (s != null) {
            World w = Bukkit.getWorld(s.getString("world", "world"));
            if (w != null) {
                return new Location(w, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                        (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
            }
        }
        return Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    public void setLobby(Location l) {
        cfg().set("lobby.world", l.getWorld().getName());
        cfg().set("lobby.x", l.getX());
        cfg().set("lobby.y", l.getY());
        cfg().set("lobby.z", l.getZ());
        cfg().set("lobby.yaw", l.getYaw());
        cfg().set("lobby.pitch", l.getPitch());
        plugin.saveConfig();
    }

    public int aliveTeamCount() {
        Set<String> units = new HashSet<>();
        for (UUID u : alive) units.add(unitKey(u));
        return units.size();
    }

    public boolean sameTeam(UUID a, UUID b) {
        if (!isTeamMode()) return false;
        TeamManager.UTeam ta = plugin.teams().get(a);
        return ta != null && ta == plugin.teams().get(b);
    }

    public Integer teamIdOf(UUID id) {
        TeamManager.UTeam t = plugin.teams().get(id);
        return t == null ? null : t.id;
    }

    /** Daftar kills semua pemain, terbanyak dulu. */
    public List<Map.Entry<UUID, Integer>> killBoard() {
        List<Map.Entry<UUID, Integer>> list = new ArrayList<>();
        for (UUID u : participants) list.add(Map.entry(u, kills(u)));
        list.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        return list;
    }

    private String unitKey(UUID id) {
        if (isTeamMode()) {
            TeamManager.UTeam t = plugin.teams().get(id);
            if (t != null) return "t" + t.id;
        }
        return "p" + id;
    }

    // ---------- join / leave ----------

    public String join(Player p) {
        UUID id = p.getUniqueId();
        if (phase != Phase.LOBBY) return "Game sedang berjalan.";
        if (admins.contains(id)) return "Matikan mode admin dulu (/uhc admin).";
        if (!participants.add(id)) return "Kamu sudah join.";
        names.put(id, p.getName());
        kills.put(id, 0);
        resetPlayer(p);
        p.teleport(lobby());
        plugin.roles().giveSelector(p);
        return null;
    }

    public String leave(Player p) {
        UUID id = p.getUniqueId();
        if (phase != Phase.LOBBY) return "Tidak bisa keluar saat game berjalan.";
        if (!participants.remove(id)) return "Kamu belum join.";
        plugin.teams().leave(id);
        kills.remove(id);
        plugin.roles().remove(id);
        plugin.roles().removeSelector(p);
        return null;
    }

    /** Admin toggle: bisa kapan saja, tanpa /uhc leave dan tanpa menunggu game selesai. */
    public String toggleAdmin(Player p) {
        UUID id = p.getUniqueId();

        if (admins.remove(id)) {
            if (phase == Phase.LOBBY) {
                p.setGameMode(GameMode.SURVIVAL);
                p.sendMessage(plugin.prefixed("<yellow>Mode admin: <red>OFF <gray>(kamu bisa /uhc join lagi)"));
            } else {
                spectators.add(id);
                p.setGameMode(GameMode.SPECTATOR);
                p.sendMessage(plugin.prefixed("<yellow>Mode admin: <red>OFF <gray>(jadi penonton sampai game selesai)"));
            }
            return null;
        }

        boolean wasPlayer = participants.contains(id);
        if (wasPlayer) removeParticipant(p, cfg().getBoolean("admin.drop-items-on-switch", true));
        spectators.remove(id);
        admins.add(id);
        p.setGameMode(GameMode.SPECTATOR);
        p.sendMessage(plugin.prefixed("<yellow>Mode admin: <green>ON"
                + (wasPlayer ? " <gray>(kamu dikeluarkan dari daftar pemain)" : "")));
        return null;
    }

    /** Hapus pemain dari game tanpa dihitung mati (tanpa kill dan tanpa pengumuman). */
    public void removeParticipant(Player p, boolean drop) {
        UUID id = p.getUniqueId();
        boolean wasAlive = alive.contains(id);

        if (wasAlive && drop && phase != Phase.LOBBY) {
            Location loc = p.getLocation();
            for (ItemStack i : p.getInventory().getContents()) {
                if (i != null && i.getType() != Material.AIR && !plugin.roles().isSelector(i)) {
                    loc.getWorld().dropItemNaturally(loc, i);
                }
            }
            p.getInventory().clear();
        }

        alive.remove(id);
        participants.remove(id);
        plugin.teams().leave(id);
        kills.remove(id);
        frozen.remove(id);
        plugin.roles().remove(id);
        plugin.roles().removeSelector(p);
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.JUMP_BOOST);

        if (wasAlive) checkWin();
    }

    public void handleJoin(Player p) {
        UUID id = p.getUniqueId();
        if (phase == Phase.LOBBY) return;
        if (admins.contains(id)) {
            p.setGameMode(GameMode.SPECTATOR);
            return;
        }
        if (alive.contains(id)) return;
        if (!participants.contains(id)) spectators.add(id);
        p.setGameMode(GameMode.SPECTATOR);
        Location l = deathLocs.get(id);
        if (l == null) {
            World w = gameWorld();
            l = w != null ? w.getSpawnLocation() : lobby();
        }
        p.teleport(l);
    }

    public void handleQuit(Player p) {
        UUID id = p.getUniqueId();
        if (phase == Phase.LOBBY) {
            if (participants.remove(id)) {
                plugin.teams().leave(id);
                kills.remove(id);
                plugin.roles().remove(id);
            }
            return;
        }
        if (!alive.contains(id)) return;

        if (phase == Phase.RUNNING) {
            Location loc = p.getLocation();
            for (ItemStack i : p.getInventory().getContents()) {
                if (i != null && i.getType() != Material.AIR) loc.getWorld().dropItemNaturally(loc, i);
            }
            p.getInventory().clear();
            plugin.broadcast("<red>" + TBRKUHC.esc(p.getName()) + " <gray>keluar dan tereliminasi.");
            handleDeath(p, null, loc);
        } else {
            alive.remove(id);
        }
    }

    // ---------- start ----------

    public String start() {
        if (phase != Phase.LOBBY) return "Game sudah berjalan.";
        participants.removeIf(u -> Bukkit.getPlayer(u) == null);
        int min = cfg().getInt("min-players", 2);
        if (participants.size() < min) return "Pemain kurang (minimal " + min + ").";
        World w = gameWorld();
        if (w == null) return "World game tidak ditemukan (cek 'world' di config.yml).";

        phase = Phase.STARTING;
        elapsed = 0;
        shrinking = false;
        deathmatch = false;
        graceDone = false;
        paused = false;
        frozen.clear();
        alive.clear();
        alive.addAll(participants);
        deathLocs.clear();
        for (UUID u : participants) kills.put(u, 0);

        WorldBorder b = w.getWorldBorder();
        b.setCenter(0, 0);
        b.setSize(cfg().getDouble("border.start-size", 2000));
        b.setDamageAmount(cfg().getDouble("border.damage", 1.0));
        b.setDamageBuffer(cfg().getDouble("border.damage-buffer", 2.0));
        w.setTime(1000);
        w.setStorm(false);

        Map<String, List<Player>> groups = new LinkedHashMap<>();
        for (UUID u : participants) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) groups.computeIfAbsent(unitKey(u), k -> new ArrayList<>()).add(p);
        }

        int countdown = Math.max(1, cfg().getInt("scatter.countdown-seconds", 5));
        int freezeTicks = (countdown + 3) * 20;
        List<Location> used = new ArrayList<>();

        for (List<Player> group : groups.values()) {
            Location base = findSpot(w, used);
            used.add(base);
            for (Player p : group) {
                resetPlayer(p);
                p.teleport(nearby(w, base));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, freezeTicks, 255, false, false, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, freezeTicks, 128, false, false, false));
            }
        }

        plugin.broadcast("<yellow>Semua pemain di-scatter! Game mulai sebentar lagi...");

        int[] left = {countdown};
        startTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (phase != Phase.STARTING) {
                    cancel();
                    return;
                }
                if (left[0] <= 0) {
                    cancel();
                    begin();
                    return;
                }
                Title t = Title.title(
                        Component.text(String.valueOf(left[0]), NamedTextColor.RED),
                        Component.text("Bersiap!", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(100)));
                for (UUID u : participants) {
                    Player p = Bukkit.getPlayer(u);
                    if (p == null) continue;
                    p.showTitle(t);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                }
                left[0]--;
            }
        }.runTaskTimer(plugin, 20L, 20L);
        return null;
    }

    private void begin() {
        alive.removeIf(u -> Bukkit.getPlayer(u) == null);
        phase = Phase.RUNNING;
        elapsed = 0;

        int heads = cfg().getInt("golden-head.start-amount", 3);
        Title t = Title.title(
                Component.text("UHC DIMULAI!", NamedTextColor.RED),
                Component.text("Semoga beruntung", NamedTextColor.GRAY));

        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            p.removePotionEffect(PotionEffectType.JUMP_BOOST);
            plugin.roles().giveKit(p);
            if (heads > 0) {
                p.getInventory().addItem(GoldenHead.create(plugin, heads)).values()
                        .forEach(i -> p.getWorld().dropItem(p.getLocation(), i));
            }
            p.showTitle(t);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1f);
        }
        plugin.broadcast("<green>UHC dimulai! PvP aktif setelah <white>" + mins("times.grace") + " menit<green>.");

        tickTask = new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        }.runTaskTimer(plugin, 20L, 20L);
        checkWin();
    }

    // ---------- tick ----------

    private void tick() {
        if (phase != Phase.RUNNING || paused) return;
        elapsed++;
        World w = gameWorld();
        if (w == null) return;
        WorldBorder b = w.getWorldBorder();
        double finalSize = cfg().getDouble("border.final-size", 100);

        int grace = mins("times.grace") * 60;
        int borderStart = mins("times.border-start") * 60;
        int dm = mins("times.deathmatch") * 60;

        if (!graceDone && elapsed >= grace) {
            graceDone = true;
            plugin.broadcast("<red><bold>Grace period selesai!</bold> <gray>PvP sekarang aktif.");
            for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 1f);
        }

        if (!shrinking) {
            if (borderStart > 60 && elapsed == borderStart - 60) {
                plugin.broadcast("<yellow>Border mulai menyempit dalam <white>1 menit<yellow>!");
            }
            if (elapsed >= borderStart) {
                shrinking = true;
                b.setSize(finalSize, Math.max(1, mins("times.border-duration") * 60L));
                plugin.broadcast("<red><bold>Border mulai menyempit!</bold> <gray>Ukuran akhir: <white>" + (int) finalSize);
            }
        }

        if (!deathmatch && elapsed >= dm) {
            deathmatch = true;
            plugin.broadcast("<dark_red><bold>DEATHMATCH!</bold> <gray>Tidak ada tempat bersembunyi lagi.");
            if (b.getSize() > finalSize + 1) b.setSize(finalSize, 30);
            if (cfg().getBoolean("deathmatch.teleport", true)) teleportToDeathmatch(w, finalSize);
        }
    }

    public String phaseName() {
        return switch (phase) {
            case LOBBY -> "Lobby";
            case STARTING -> "Scatter";
            case ENDING -> "Selesai";
            case RUNNING -> {
                if (paused) yield "Pause";
                if (deathmatch) yield "Deathmatch";
                if (shrinking) yield "Border menyempit";
                if (isGrace()) yield "Grace period";
                yield "PvP";
            }
        };
    }

    public String nextInfo() {
        if (phase != Phase.RUNNING) return "-";
        int grace = mins("times.grace") * 60;
        int bs = mins("times.border-start") * 60;
        int dm = mins("times.deathmatch") * 60;
        if (elapsed < grace) return "PvP aktif dalam " + fmt(grace - elapsed);
        if (!shrinking) return "Border menyempit dalam " + fmt(Math.max(0, bs - elapsed));
        if (!deathmatch) return "Deathmatch dalam " + fmt(Math.max(0, dm - elapsed));
        return "-";
    }

    public static String fmt(int sec) {
        int h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%02d:%02d", m, s);
    }

    // ---------- death / win ----------

    public void handleDeath(Player victim, Player killer, Location loc) {
        UUID id = victim.getUniqueId();
        if (!alive.remove(id)) return;
        deathLocs.put(id, loc);
        if (killer != null && !killer.getUniqueId().equals(id) && participants.contains(killer.getUniqueId())) {
            kills.merge(killer.getUniqueId(), 1, Integer::sum);
        }
        checkWin();
    }

    private void checkWin() {
        if (phase != Phase.RUNNING) return;
        Set<String> units = new HashSet<>();
        for (UUID u : alive) units.add(unitKey(u));
        if (units.size() > 1) return;

        if (units.isEmpty()) {
            end("<yellow>Seri! Tidak ada pemenang.");
            return;
        }
        StringJoiner sj = new StringJoiner(", ");
        for (UUID u : alive) sj.add(TBRKUHC.esc(name(u)));
        end("<gold><bold>PEMENANG:</bold> <white>" + sj);
    }

    private void end(String winnerMini) {
        if (phase == Phase.ENDING || phase == Phase.LOBBY) return;
        phase = Phase.ENDING;
        cancelTasks();

        plugin.broadcast(winnerMini);
        Title t = Title.title(TBRKUHC.mm("<gold><bold>GAME SELESAI"), TBRKUHC.mm(winnerMini));
        for (UUID u : everyone()) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) p.showTitle(t);
        }
        long delay = Math.max(1, cfg().getInt("end-delay-seconds", 10)) * 20L;
        endTask = Bukkit.getScheduler().runTaskLater(plugin, this::finish, delay);
    }

    public String stop() {
        if (phase == Phase.LOBBY) return "Tidak ada game yang berjalan.";
        cancelTasks();
        plugin.broadcast("<red>Game dihentikan oleh admin.");
        finish();
        return null;
    }

    private Set<UUID> everyone() {
        Set<UUID> all = new HashSet<>(participants);
        all.addAll(admins);
        all.addAll(spectators);
        return all;
    }

    private void finish() {
        cancelTasks();
        World w = gameWorld();
        if (w != null) w.getWorldBorder().reset();
        Location lobby = lobby();
        for (UUID u : everyone()) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            resetPlayer(p);
            p.teleport(lobby);
        }
        participants.clear();
        alive.clear();
        admins.clear();
        spectators.clear();
        kills.clear();
        deathLocs.clear();
        names.clear();
        plugin.teams().clear();
        plugin.roles().clear();
        frozen.clear();
        paused = false;
        graceDone = false;
        phase = Phase.LOBBY;
        elapsed = 0;
        shrinking = false;
        deathmatch = false;
    }

    private void cancelTasks() {
        if (tickTask != null) tickTask.cancel();
        if (startTask != null) startTask.cancel();
        if (endTask != null) endTask.cancel();
        tickTask = startTask = endTask = null;
    }

    public void shutdown() {
        cancelTasks();
        if (phase != Phase.LOBBY) {
            World w = gameWorld();
            if (w != null) w.getWorldBorder().reset();
        }
    }

    // ---------- fitur admin ----------

    public String pause() {
        if (phase != Phase.RUNNING) return "Game tidak sedang berjalan.";
        if (paused) return "Game sudah di-pause.";
        paused = true;
        World w = gameWorld();
        if (w != null) w.getWorldBorder().setSize(w.getWorldBorder().getSize());
        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) applyFreeze(p);
        }
        plugin.broadcast("<yellow>Game di-pause oleh admin.");
        return null;
    }

    public String resume() {
        if (phase != Phase.RUNNING) return "Game tidak sedang berjalan.";
        if (!paused) return "Game tidak sedang di-pause.";
        paused = false;
        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && !frozen.contains(u)) removeFreeze(p);
        }
        World w = gameWorld();
        if (w != null && shrinking) {
            double finalSize = cfg().getDouble("border.final-size", 100);
            long remaining = mins("times.border-start") * 60L + mins("times.border-duration") * 60L - elapsed;
            if (remaining > 0) w.getWorldBorder().setSize(finalSize, remaining);
            else w.getWorldBorder().setSize(finalSize);
        }
        plugin.broadcast("<green>Game dilanjutkan!");
        return null;
    }

    public String skip(String what) {
        if (phase != Phase.RUNNING) return "Game tidak sedang berjalan.";
        switch (what.toLowerCase()) {
            case "grace" -> elapsed = Math.max(elapsed, mins("times.grace") * 60 - 1);
            case "border" -> elapsed = Math.max(elapsed, mins("times.border-start") * 60 - 1);
            case "deathmatch" -> elapsed = Math.max(elapsed, mins("times.deathmatch") * 60 - 1);
            default -> {
                return "Pilih: grace, border, atau deathmatch.";
            }
        }
        plugin.broadcast("<yellow>Admin melompati fase <white>" + what.toLowerCase() + "<yellow>.");
        return null;
    }

    public String shrinkNow() {
        if (phase != Phase.RUNNING) return "Game tidak sedang berjalan.";
        if (shrinking) return "Border sudah menyempit.";
        World w = gameWorld();
        if (w == null) return "World game tidak ditemukan.";
        shrinking = true;
        double finalSize = cfg().getDouble("border.final-size", 100);
        w.getWorldBorder().setSize(finalSize, Math.max(1, mins("times.border-duration") * 60L));
        plugin.broadcast("<red><bold>Border mulai menyempit!</bold> <gray>(oleh admin)");
        return null;
    }

    public String revive(Player t) {
        UUID id = t.getUniqueId();
        if (phase != Phase.RUNNING) return "Game tidak sedang berjalan.";
        if (!participants.contains(id)) return t.getName() + " bukan pemain.";
        if (alive.contains(id)) return t.getName() + " masih hidup.";
        Location l = deathLocs.remove(id);
        if (l == null) {
            World w = gameWorld();
            l = w != null ? w.getSpawnLocation() : lobby();
        }
        alive.add(id);
        resetPlayer(t);
        t.teleport(l);
        if (paused) applyFreeze(t);
        plugin.broadcast("<green>" + TBRKUHC.esc(t.getName()) + " <gray>dihidupkan kembali oleh admin.");
        return null;
    }

    public String eliminate(Player t) {
        UUID id = t.getUniqueId();
        if (phase != Phase.RUNNING) return "Game tidak sedang berjalan.";
        if (!alive.contains(id)) return t.getName() + " tidak sedang hidup di game.";
        Location loc = t.getLocation();
        for (ItemStack i : t.getInventory().getContents()) {
            if (i != null && i.getType() != Material.AIR) loc.getWorld().dropItemNaturally(loc, i);
        }
        t.getInventory().clear();
        t.removePotionEffect(PotionEffectType.SLOWNESS);
        t.removePotionEffect(PotionEffectType.JUMP_BOOST);
        frozen.remove(id);
        t.setGameMode(GameMode.SPECTATOR);
        plugin.broadcast("<red>" + TBRKUHC.esc(t.getName()) + " <gray>dieliminasi oleh admin.");
        handleDeath(t, null, loc);
        return null;
    }

    public String kick(Player t) {
        if (!participants.contains(t.getUniqueId())) return t.getName() + " bukan pemain.";
        removeParticipant(t, true);
        resetPlayer(t);
        t.teleport(lobby());
        plugin.broadcast("<red>" + TBRKUHC.esc(t.getName()) + " <gray>dikeluarkan dari game oleh admin.");
        return null;
    }

    public String setKills(Player t, int n) {
        if (!participants.contains(t.getUniqueId())) return t.getName() + " bukan pemain.";
        kills.put(t.getUniqueId(), Math.max(0, n));
        return null;
    }

    public String freeze(Player t, boolean on) {
        UUID id = t.getUniqueId();
        if (on) {
            frozen.add(id);
            applyFreeze(t);
        } else {
            frozen.remove(id);
            if (!paused) removeFreeze(t);
        }
        return null;
    }

    public String setRole(Player t, Role r) {
        UUID id = t.getUniqueId();
        if (!participants.contains(id)) return t.getName() + " bukan pemain.";
        plugin.roles().set(id, r);
        if (phase == Phase.RUNNING && alive.contains(id)) plugin.roles().giveKit(t);
        return null;
    }

    public List<String> playerLines() {
        List<String> out = new ArrayList<>();
        for (UUID u : participants) {
            Role r = plugin.roles().get(u);
            Integer tid = isTeamMode() ? teamIdOf(u) : null;
            String state = phase == Phase.LOBBY ? "lobby" : (alive.contains(u) ? "<green>hidup" : "<red>mati");
            out.add((phase == Phase.LOBBY || alive.contains(u) ? "<white>" : "<dark_gray>") + TBRKUHC.esc(name(u))
                    + "<gray> | " + (tid != null ? "T" + tid : "-")
                    + " | " + (r != null ? r.display : "-")
                    + " | " + state + "<gray> | kills <yellow>" + kills(u));
        }
        return out;
    }

    private void applyFreeze(Player p) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, PotionEffect.INFINITE_DURATION, 255, false, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, PotionEffect.INFINITE_DURATION, 128, false, false, false));
    }

    private void removeFreeze(Player p) {
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.JUMP_BOOST);
    }

    /** Saat timer deathmatch habis: semua pemain hidup dipindah melingkar di sekeliling gunung (0,0). */
    private void teleportToDeathmatch(World w, double finalSize) {
        double r = cfg().getDouble("deathmatch.radius", 34);
        r = Math.max(10, Math.min(r, finalSize / 2 - 4));
        int protect = cfg().getInt("deathmatch.protect-seconds", 5);

        Map<String, List<Player>> groups = new LinkedHashMap<>();
        for (UUID u : alive) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) groups.computeIfAbsent(unitKey(u), k -> new ArrayList<>()).add(p);
        }
        int n = groups.size();
        if (n == 0) return;

        int i = 0;
        for (List<Player> group : groups.values()) {
            double ang = 2 * Math.PI * i / n;
            i++;
            for (Player p : group) {
                double x = r * Math.cos(ang) + random.nextInt(5) - 2;
                double z = r * Math.sin(ang) + random.nextInt(5) - 2;
                Location loc = spotNear(w, (int) Math.round(x), (int) Math.round(z));
                loc.setYaw((float) Math.toDegrees(Math.atan2(x, -z)));
                loc.setPitch(0f);
                p.teleport(loc);
                if (protect > 0) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, protect * 20, 4, false, false, true));
                }
            }
        }
        plugin.broadcast("<dark_red>Semua pemain dipindahkan ke gunung es untuk deathmatch!");
    }

    private Location spotNear(World w, int x, int z) {
        int[][] offs = {{0, 0}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {3, 3}, {-3, -3}, {3, -3}, {-3, 3},
                {5, 0}, {-5, 0}, {0, 5}, {0, -5}};
        for (int[] o : offs) {
            Location l = surface(w, x + o[0], z + o[1]);
            if (l != null) return l;
        }
        return w.getHighestBlockAt(x, z).getLocation().add(0.5, 1, 0.5);
    }

    // ---------- helpers ----------

    public void resetPlayer(Player p) {
        p.setGameMode(GameMode.SURVIVAL);
        p.getInventory().clear();
        p.getInventory().setArmorContents(new ItemStack[4]);
        p.getInventory().setItemInOffHand(null);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        p.setAbsorptionAmount(0);
        p.setHealth(20.0);
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setExp(0);
        p.setLevel(0);
        p.setFireTicks(0);
        p.setFallDistance(0);
    }

    private Location surface(World w, int x, int z) {
        Block top = w.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Material m = top.getType();
        if (top.isLiquid() || !m.isSolid() || UNSAFE.contains(m)
                || Tag.LOGS.isTagged(m) || Tag.LEAVES.isTagged(m)) return null;
        return top.getLocation().add(0.5, 1, 0.5);
    }

    private Location findSpot(World w, List<Location> used) {
        int r = Math.max(10, (int) (w.getWorldBorder().getSize() / 2) - 25);
        double minDist = cfg().getDouble("scatter.min-distance", 100);
        Location best = null;
        for (int i = 0; i < 80; i++) {
            int x = random.nextInt(r * 2 + 1) - r;
            int z = random.nextInt(r * 2 + 1) - r;
            Location loc = surface(w, x, z);
            if (loc == null) continue;
            if (loc.getX() * loc.getX() + loc.getZ() * loc.getZ() < 40 * 40) continue;
            best = loc;
            double need = i < 50 ? minDist : minDist / 4;
            boolean ok = true;
            for (Location u : used) {
                double dx = u.getX() - loc.getX(), dz = u.getZ() - loc.getZ();
                if (dx * dx + dz * dz < need * need) {
                    ok = false;
                    break;
                }
            }
            if (ok) return loc;
        }
        return best != null ? best : w.getSpawnLocation();
    }

    private Location nearby(World w, Location base) {
        for (int i = 0; i < 10; i++) {
            Location l = surface(w, base.getBlockX() + random.nextInt(7) - 3, base.getBlockZ() + random.nextInt(7) - 3);
            if (l != null) return l;
        }
        return base.clone();
    }
}
