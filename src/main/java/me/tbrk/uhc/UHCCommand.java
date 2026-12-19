package me.tbrk.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;

public final class UHCCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBS = List.of(
            "join", "leave", "status", "help", "team", "role",
            "start", "stop", "reload", "admin", "settime", "border", "mode", "setlobby",
            "pause", "resume", "skip", "broadcast", "players", "revive", "eliminate", "kick",
            "heal", "feed", "give", "setkills", "freeze", "unfreeze", "invsee", "tp", "tphere", "setrole", "buildlobby", "buildvolcano");
    private static final Set<String> PUBLIC = Set.of("join", "leave", "status", "help", "team", "role");
    private static final List<String> PLAYER_ARG1 = List.of(
            "revive", "eliminate", "kick", "heal", "feed", "freeze", "unfreeze", "invsee", "tp", "tphere",
            "setkills", "setrole");

    private final TBRKUHC plugin;
    private final TeamCommand teamCmd;

    public UHCCommand(TBRKUHC plugin) {
        this.plugin = plugin;
        this.teamCmd = new TeamCommand(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase();
        if (!PUBLIC.contains(sub) && !sender.hasPermission("uhc.admin")) {
            plugin.err(sender, "Kamu tidak punya izin.");
            return true;
        }
        Game g = plugin.game();

        switch (sub) {
            case "join" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                String r = g.join(p);
                if (r != null) {
                    plugin.err(sender, r);
                } else {
                    plugin.broadcast("<green>" + TBRKUHC.esc(p.getName()) + " <gray>bergabung. ("
                            + g.participants().size() + " pemain)");
                    p.sendMessage(plugin.prefixed("<yellow>Pilih role lewat item <white>Nether Star<yellow> di hotbar."));
                }
            }
            case "leave" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                String r = g.leave(p);
                if (r != null) plugin.err(sender, r); else plugin.ok(sender, "Kamu keluar dari UHC.");
            }
            case "role" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                if (g.getPhase() != Game.Phase.LOBBY || !g.isParticipant(p.getUniqueId())) {
                    plugin.err(sender, "Role hanya bisa dipilih di lobby setelah /uhc join.");
                    return true;
                }
                plugin.roles().openGui(p);
            }
            case "status" -> status(sender);
            case "team" -> {
                if (args.length >= 2 && Set.of("add", "remove", "disband").contains(args[1].toLowerCase())) {
                    if (!sender.hasPermission("uhc.admin")) { plugin.err(sender, "Kamu tidak punya izin."); return true; }
                    adminTeam(sender, args);
                    return true;
                }
                teamCmd.onCommand(sender, cmd, label, Arrays.copyOfRange(args, 1, args.length));
            }
            case "start" -> {
                String r = g.start();
                if (r != null) plugin.err(sender, r);
            }
            case "stop" -> {
                String r = g.stop();
                if (r != null) plugin.err(sender, r);
            }
            case "reload" -> {
                plugin.reloadAll();
                plugin.ok(sender, "Config dimuat ulang. Fase yang belum dimulai memakai nilai baru.");
            }
            case "admin" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                String r = g.toggleAdmin(p);
                if (r != null) plugin.err(sender, r);
            }
            case "setlobby" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                g.setLobby(p.getLocation());
                plugin.ok(sender, "Lobby diatur di posisimu.");
            }
            case "buildlobby" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                int r = 14;
                if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
                    plugin.err(sender, "Ini akan MENGHAPUS semua blok dalam radius " + r
                            + " (tinggi 8) dari posisimu lalu membangun lobby. Ketik /uhc buildlobby confirm untuk lanjut.");
                    return true;
                }
                Location spawn = LobbyBuilder.build(p.getLocation(), r);
                g.setLobby(spawn);
                p.teleport(spawn);
                plugin.ok(sender, "Lobby selesai dibangun dan lokasi lobby sudah diatur.");
            }
            case "buildvolcano" -> {
                World w = g.gameWorld();
                if (w == null) { plugin.err(sender, "World game tidak ditemukan."); return true; }
                if (args.length < 2 || !args[1].equalsIgnoreCase("confirm")) {
                    plugin.err(sender, "Ini akan MENGHAPUS blok dalam radius " + VolcanoBuilder.RADIUS
                            + " dari titik tengah (0,0) world game, lalu membangun gunung es dengan kawah air. "
                            + "Ketik /uhc buildvolcano confirm untuk lanjut.");
                    return true;
                }
                if (plugin.getConfig().isConfigurationSection("lobby")) {
                    Location lb = g.lobby();
                    if (lb.getWorld() != null && lb.getWorld().equals(w)
                            && Math.hypot(lb.getX(), lb.getZ()) < VolcanoBuilder.RADIUS + 20) {
                        plugin.err(sender, "Lobby terlalu dekat dengan tengah world. Pindahkan lobby dulu (jarak minimal "
                                + (VolcanoBuilder.RADIUS + 20) + " blok dari 0,0).");
                        return true;
                    }
                }
                plugin.ok(sender, "Membangun gunung es di tengah world... tunggu beberapa detik.");
                VolcanoBuilder.build(plugin, w, () -> plugin.ok(sender, "Gunung es selesai dibangun di tengah world!"));
            }
            case "mode" -> {
                if (args.length < 2 || !(args[1].equalsIgnoreCase("solo") || args[1].equalsIgnoreCase("team"))) {
                    plugin.err(sender, "Pakai: /uhc mode <solo|team>");
                    return true;
                }
                if (g.getPhase() != Game.Phase.LOBBY) { plugin.err(sender, "Hanya bisa saat lobby."); return true; }
                plugin.getConfig().set("mode", args[1].toLowerCase());
                plugin.saveConfig();
                if (args[1].equalsIgnoreCase("solo")) plugin.teams().clear();
                plugin.ok(sender, "Mode: " + args[1].toLowerCase());
            }
            case "settime" -> {
                if (args.length < 3) { plugin.err(sender, "Pakai: /uhc settime <grace|border|shrink|deathmatch> <menit>"); return true; }
                String key = switch (args[1].toLowerCase()) {
                    case "grace" -> "times.grace";
                    case "border" -> "times.border-start";
                    case "shrink" -> "times.border-duration";
                    case "deathmatch" -> "times.deathmatch";
                    default -> null;
                };
                Integer v = parseInt(args[2]);
                if (key == null || v == null || v < 1) {
                    plugin.err(sender, "Pakai: /uhc settime <grace|border|shrink|deathmatch> <menit>");
                    return true;
                }
                plugin.getConfig().set(key, v);
                plugin.saveConfig();
                plugin.ok(sender, args[1].toLowerCase() + " = " + v + " menit (berlaku untuk fase yang belum dimulai).");
            }
            case "border" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("shrinknow")) {
                    String r = g.shrinkNow();
                    if (r != null) plugin.err(sender, r);
                    return true;
                }
                if (args.length < 3) { plugin.err(sender, "Pakai: /uhc border <start|final|set> <ukuran> atau shrinknow"); return true; }
                Double v = parseDouble(args[2]);
                if (v == null || v < 1) { plugin.err(sender, "Ukuran tidak valid."); return true; }
                switch (args[1].toLowerCase()) {
                    case "start" -> {
                        plugin.getConfig().set("border.start-size", v);
                        plugin.saveConfig();
                        plugin.ok(sender, "Ukuran awal border: " + v.intValue());
                    }
                    case "final" -> {
                        plugin.getConfig().set("border.final-size", v);
                        plugin.saveConfig();
                        plugin.ok(sender, "Ukuran akhir border: " + v.intValue());
                    }
                    case "set" -> {
                        World w = g.gameWorld();
                        if (w == null) { plugin.err(sender, "World game tidak ditemukan."); return true; }
                        w.getWorldBorder().setSize(v);
                        plugin.ok(sender, "Border diubah langsung ke " + v.intValue());
                    }
                    default -> plugin.err(sender, "Pakai: /uhc border <start|final|set> <ukuran>");
                }
            }

            // ----- fitur admin -----
            case "pause" -> {
                String r = g.pause();
                if (r != null) plugin.err(sender, r);
            }
            case "resume" -> {
                String r = g.resume();
                if (r != null) plugin.err(sender, r);
            }
            case "skip" -> {
                if (args.length < 2) { plugin.err(sender, "Pakai: /uhc skip <grace|border|deathmatch>"); return true; }
                String r = g.skip(args[1]);
                if (r != null) plugin.err(sender, r);
            }
            case "broadcast" -> {
                if (args.length < 2) { plugin.err(sender, "Pakai: /uhc broadcast <pesan>"); return true; }
                String msg = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                plugin.getServer().broadcast(plugin.prefixed("<white>" + msg));
            }
            case "players" -> {
                List<String> lines = g.playerLines();
                sender.sendMessage(plugin.prefixed("<red><bold>Pemain (" + lines.size() + ")"));
                for (String line : lines) sender.sendMessage(TBRKUHC.mm(line));
            }
            case "revive" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                String r = g.revive(t);
                if (r != null) plugin.err(sender, r);
            }
            case "eliminate" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                String r = g.eliminate(t);
                if (r != null) plugin.err(sender, r);
            }
            case "kick" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                String r = g.kick(t);
                if (r != null) plugin.err(sender, r);
            }
            case "heal" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                t.setHealth(20.0);
                t.setFoodLevel(20);
                t.setSaturation(20f);
                t.setFireTicks(0);
                plugin.ok(sender, t.getName() + " disembuhkan.");
            }
            case "feed" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                t.setFoodLevel(20);
                t.setSaturation(20f);
                plugin.ok(sender, t.getName() + " dikenyangkan.");
            }
            case "give" -> {
                if (args.length < 3 || !args[1].equalsIgnoreCase("goldenhead")) {
                    plugin.err(sender, "Pakai: /uhc give goldenhead <pemain> [jumlah]");
                    return true;
                }
                Player t = target(sender, args, 2);
                if (t == null) return true;
                Integer n = args.length > 3 ? parseInt(args[3]) : Integer.valueOf(1);
                if (n == null || n < 1 || n > 64) { plugin.err(sender, "Jumlah harus 1-64."); return true; }
                t.getInventory().addItem(GoldenHead.create(plugin, n)).values()
                        .forEach(i -> t.getWorld().dropItem(t.getLocation(), i));
                plugin.ok(sender, n + " golden head diberikan ke " + t.getName() + ".");
            }
            case "setkills" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                Integer n = args.length > 2 ? parseInt(args[2]) : null;
                if (n == null || n < 0) { plugin.err(sender, "Pakai: /uhc setkills <pemain> <angka>"); return true; }
                String r = g.setKills(t, n);
                if (r != null) plugin.err(sender, r); else plugin.ok(sender, "Kills " + t.getName() + " = " + n);
            }
            case "freeze" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                g.freeze(t, true);
                plugin.ok(sender, t.getName() + " di-freeze.");
            }
            case "unfreeze" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                g.freeze(t, false);
                plugin.ok(sender, t.getName() + " tidak lagi di-freeze.");
            }
            case "invsee" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                Player t = target(sender, args, 1);
                if (t == null) return true;
                p.openInventory(t.getInventory());
            }
            case "tp" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                Player t = target(sender, args, 1);
                if (t == null) return true;
                p.teleport(t);
            }
            case "tphere" -> {
                if (!(sender instanceof Player p)) { plugin.err(sender, "Hanya untuk pemain."); return true; }
                Player t = target(sender, args, 1);
                if (t == null) return true;
                t.teleport(p);
                plugin.ok(sender, t.getName() + " ditarik ke posisimu.");
            }
            case "setrole" -> {
                Player t = target(sender, args, 1);
                if (t == null) return true;
                Role role = args.length > 2 ? Role.parse(args[2]) : null;
                if (role == null) {
                    plugin.err(sender, "Pakai: /uhc setrole <pemain> <enchanter|miner|trapper|bowwer>");
                    return true;
                }
                String r = g.setRole(t, role);
                if (r != null) plugin.err(sender, r); else plugin.ok(sender, "Role " + t.getName() + " = " + role.display);
            }
            default -> help(sender);
        }
        return true;
    }

    private void adminTeam(CommandSender sender, String[] args) {
        TeamManager tm = plugin.teams();
        switch (args[1].toLowerCase()) {
            case "add" -> {
                Player t = target(sender, args, 2);
                if (t == null) return;
                if (args.length < 4) { plugin.err(sender, "Pakai: /uhc team add <pemain> <tim|new>"); return; }
                if (!plugin.game().isParticipant(t.getUniqueId())) { plugin.err(sender, t.getName() + " bukan pemain."); return; }
                Integer id = args[3].equalsIgnoreCase("new") ? null : parseInt(args[3]);
                if (id == null && !args[3].equalsIgnoreCase("new")) { plugin.err(sender, "Nomor tim tidak valid."); return; }
                String r = tm.forceAdd(t.getUniqueId(), id);
                if (r != null) plugin.err(sender, r); else plugin.ok(sender, t.getName() + " dimasukkan ke tim.");
            }
            case "remove" -> {
                Player t = target(sender, args, 2);
                if (t == null) return;
                String r = tm.leave(t.getUniqueId());
                if (r != null) plugin.err(sender, r); else plugin.ok(sender, t.getName() + " dikeluarkan dari tim.");
            }
            case "disband" -> {
                Integer id = args.length > 2 ? parseInt(args[2]) : null;
                if (id == null) { plugin.err(sender, "Pakai: /uhc team disband <nomor tim>"); return; }
                String r = tm.disband(id);
                if (r != null) plugin.err(sender, r); else plugin.ok(sender, "Tim #" + id + " dibubarkan.");
            }
            default -> plugin.err(sender, "Pakai: /uhc team <add|remove|disband>");
        }
    }

    private Player target(CommandSender sender, String[] args, int idx) {
        if (args.length <= idx) {
            plugin.err(sender, "Sebutkan nama pemain.");
            return null;
        }
        Player t = Bukkit.getPlayerExact(args[idx]);
        if (t == null) plugin.err(sender, "Pemain tidak ditemukan.");
        return t;
    }

    private void status(CommandSender s) {
        Game g = plugin.game();
        World w = g.gameWorld();
        s.sendMessage(plugin.prefixed("<red><bold>Status UHC"));
        s.sendMessage(TBRKUHC.mm("<gray>Fase: <white>" + g.phaseName()));
        s.sendMessage(TBRKUHC.mm("<gray>Mode: <white>" + (g.isTeamMode() ? "Team" : "Solo")));
        s.sendMessage(TBRKUHC.mm("<gray>Pemain: <white>" + g.participants().size()
                + " <gray>| Hidup: <white>" + g.aliveCount()));
        if (g.getPhase() != Game.Phase.LOBBY) {
            s.sendMessage(TBRKUHC.mm("<gray>Timer: <white>" + Game.fmt(g.getElapsed())
                    + " <gray>| " + g.nextInfo()));
        }
        if (w != null) {
            s.sendMessage(TBRKUHC.mm("<gray>Border: <white>±" + (int) (w.getWorldBorder().getSize() / 2)
                    + " <gray>(akhir: <white>±"
                    + (int) (plugin.getConfig().getDouble("border.final-size", 100) / 2) + "<gray>)"));
        }
    }

    private void help(CommandSender s) {
        s.sendMessage(plugin.prefixed("<red><bold>Bantuan"));
        s.sendMessage(TBRKUHC.mm("<yellow>/uhc join|leave|status|role"));
        s.sendMessage(TBRKUHC.mm("<yellow>/team create|invite|accept|deny|leave|list"));
        if (s.hasPermission("uhc.admin")) {
            s.sendMessage(TBRKUHC.mm("<gold>Game: /uhc start|stop|pause|resume|reload|admin|setlobby"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc skip <grace|border|deathmatch>, /uhc broadcast <pesan>"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc settime <grace|border|shrink|deathmatch> <menit>"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc border <start|final|set> <ukuran> | shrinknow"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc mode <solo|team>, /uhc buildlobby|buildvolcano confirm"));
            s.sendMessage(TBRKUHC.mm("<gold>Pemain: /uhc players|revive|eliminate|kick|heal|feed|freeze|unfreeze <pemain>"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc give goldenhead <pemain> [n], /uhc setkills <pemain> <n>"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc setrole <pemain> <role>, /uhc invsee|tp|tphere <pemain>"));
            s.sendMessage(TBRKUHC.mm("<gold>/uhc team add <pemain> <tim|new> | remove <pemain> | disband <tim>"));
        }
    }

    private static Integer parseInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
    }

    private static Double parseDouble(String s) {
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return null; }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        boolean admin = sender.hasPermission("uhc.admin");

        if (args.length == 1) {
            for (String s : SUBS) {
                if (!PUBLIC.contains(s) && !admin) continue;
                if (s.startsWith(args[0].toLowerCase())) out.add(s);
            }
            return out;
        }

        String sub = args[0].toLowerCase();
        if (!PUBLIC.contains(sub) && !admin) return out;

        List<String> opts = List.of();
        if (args.length == 2) {
            if (PLAYER_ARG1.contains(sub)) {
                opts = onlineNames();
            } else {
                opts = switch (sub) {
                    case "settime" -> List.of("grace", "border", "shrink", "deathmatch");
                    case "border" -> List.of("start", "final", "set", "shrinknow");
                    case "mode" -> List.of("solo", "team");
                    case "skip" -> List.of("grace", "border", "deathmatch");
                    case "give" -> List.of("goldenhead");
                    case "buildlobby", "buildvolcano" -> List.of("confirm");
                    case "team" -> admin
                            ? List.of("create", "invite", "accept", "deny", "leave", "list", "add", "remove", "disband")
                            : List.of("create", "invite", "accept", "deny", "leave", "list");
                    default -> List.of();
                };
            }
        } else if (args.length == 3) {
            switch (sub) {
                case "setrole" -> opts = Arrays.stream(Role.values()).map(Role::key).toList();
                case "give" -> opts = onlineNames();
                case "team" -> {
                    String a1 = args[1].toLowerCase();
                    if (a1.equals("add") || a1.equals("remove") || a1.equals("invite")) opts = onlineNames();
                }
                default -> { }
            }
        } else if (args.length == 4 && sub.equals("team") && args[1].equalsIgnoreCase("add")) {
            opts = List.of("new");
        }

        String prefix = args[args.length - 1].toLowerCase();
        for (String s : opts) if (s.toLowerCase().startsWith(prefix)) out.add(s);
        return out;
    }

    private List<String> onlineNames() {
        List<String> names = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
        return names;
    }
}
