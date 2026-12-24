package com.pandamc.pvp;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class PandaPvP extends JavaPlugin implements TabExecutor {
    Cfg cfg;
    Stats stats;
    Kits kits;
    Items items;
    Game game;
    Ffa ffa;
    Boards boards;
    Gui gui;
    private Store players;

    @Override
    public void onEnable() {
        cfg = new Cfg(this);
        players = new Store(this, "players.yml");
        stats = new Stats(players);
        kits = new Kits(this, players);
        items = new Items(this);
        game = new Game(this);
        ffa = new Ffa(this);
        boards = new Boards(this);
        gui = new Gui(this);
        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        getCommand("duel").setExecutor(this);
        getCommand("duel").setTabCompleter(this);
        getCommand("ffa").setExecutor(this);
        getCommand("ffa").setTabCompleter(this);
        getCommand("practice").setExecutor(this);
        getCommand("practice").setTabCompleter(this);
        getLogger().info("PANDA.pvp enabled. Practice world = '" + getConfig().getString("world", "spawn_practice")
                + "', arenas ready = " + game.validArenaCount());
    }

    @Override
    public void onDisable() {
        if (ffa != null) ffa.shutdown();
        if (game != null) game.shutdown();
        if (boards != null) boards.shutdown();
        if (gui != null) gui.stop();
        if (stats != null) stats.save();
    }

    // ───────────── commands ─────────────
    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) {
            cfg.send(s, "not-player");
            return true;
        }
        if (c.getName().equals("duel")) {
            if (!perm(p, "pandapvp.duel")) return true;
            gui.openDuel(p);
            return true;
        }
        if (c.getName().equals("ffa")) {
            if (!perm(p, "pandapvp.ffa")) return true;
            if (a.length > 0 && a[0].equalsIgnoreCase("leave")) {
                if (ffa.has(p.getUniqueId())) ffa.leave(p, true);
                else cfg.send(p, "not-in-ffa");
            } else {
                gui.openModes(p, "ffa");
            }
            return true;
        }
        String sub = a.length == 0 ? "info" : a[0].toLowerCase();
        switch (sub) {
            case "info", "help" -> cfg.send(p, "practice-info");
            case "kit", "key" -> {
                if (!perm(p, "pandapvp.kitedit")) return true;
                if (a.length >= 2 && !a[1].equalsIgnoreCase("edit")) cfg.send(p, "usage");
                else gui.openKitSelect(p);
            }
            case "leave" -> {
                if (ffa.has(p.getUniqueId())) ffa.leave(p, true);
                else if (game.isQueued(p.getUniqueId())) game.leaveQueue(p, false);
                else if (game.matchOf(p.getUniqueId()) != null) game.forfeit(p);
                else cfg.send(p, "not-in-queue");
            }
            case "stats" -> {
                if (perm(p, "pandapvp.stats")) showStats(p);
            }
            case "set" -> setCommand(p, a);
            case "reload" -> {
                if (!game.isAdmin(p)) {
                    cfg.send(p, "no-permission");
                    return true;
                }
                cfg.reload();
                kits.reload();
                game.reload();
                ffa.reload();
                boards.reload();
                cfg.send(p, "reloaded");
            }
            case "arenas" -> {
                if (!game.isAdmin(p)) {
                    cfg.send(p, "no-permission");
                    return true;
                }
                for (String line : game.arenaInfo().split("\n")) p.sendMessage(Cfg.c(line));
            }
            default -> cfg.send(p, "usage");
        }
        return true;
    }

    private void showStats(Player p) {
        UUID id = p.getUniqueId();
        int wins = stats.get(id, "wins");
        int losses = stats.get(id, "losses");
        int kills = stats.get(id, "kills");
        int deaths = stats.get(id, "deaths");
        double kd = Math.round(kills * 100.0 / Math.max(1, deaths)) / 100.0;
        int fk = stats.get(id, "ffa_kills");
        int fd = stats.get(id, "ffa_deaths");
        double fkd = Math.round(fk * 100.0 / Math.max(1, fd)) / 100.0;
        cfg.send(p, "stats", "%wins%", String.valueOf(wins), "%losses%", String.valueOf(losses),
                "%kills%", String.valueOf(kills), "%deaths%", String.valueOf(deaths), "%kd%", String.valueOf(kd),
                "%fkills%", String.valueOf(fk), "%fdeaths%", String.valueOf(fd), "%fkd%", String.valueOf(fkd));
    }

    private boolean perm(Player p, String node) {
        if (p.hasPermission(node) || game.isAdmin(p)) return true;
        cfg.send(p, "no-permission");
        return false;
    }

    /** /practice set player <1|2> [arena]   or   /practice set ffa <spawn|exit>   or   /practice set lobby */
    private void setCommand(Player p, String[] a) {
        if (!game.isAdmin(p)) {
            cfg.send(p, "no-permission");
            return;
        }
        if (a.length >= 2 && a[1].equalsIgnoreCase("lobby")) {
            game.setLobby(p.getLocation());
            cfg.send(p, "lobby-set");
            return;
        }
        if (a.length >= 3 && a[1].equalsIgnoreCase("ffa")) {
            String which = a[2].toLowerCase();
            if (!which.equals("spawn") && !which.equals("exit")) {
                cfg.send(p, "usage-set");
                return;
            }
            ffa.set(which, p.getLocation());
            cfg.send(p, "ffa-set", "%what%", which);
            return;
        }
        if (a.length < 3 || !a[1].equalsIgnoreCase("player")) {
            cfg.send(p, "usage-set");
            return;
        }
        int n;
        try {
            n = Integer.parseInt(a[2]);
        } catch (NumberFormatException e) {
            n = 0;
        }
        if (n != 1 && n != 2) {
            cfg.send(p, "usage-set");
            return;
        }
        String id = a.length > 3 ? a[3].toLowerCase() : "main";
        if (!id.matches("[a-z0-9_-]{1,32}")) {
            cfg.send(p, "bad-arena-id");
            return;
        }
        game.setSpawn(id, n, p.getLocation());
        cfg.send(p, "spawn-saved", "%n%", String.valueOf(n), "%arena%", id);
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (c.getName().equals("ffa")) {
            if (a.length == 1 && "leave".startsWith(a[0].toLowerCase())) out.add("leave");
            return out;
        }
        if (!c.getName().equals("practice")) return out;
        boolean admin = s instanceof Player p && game.isAdmin(p);
        if (a.length == 1) {
            List<String> all = new ArrayList<>(List.of("info", "kit", "stats", "leave"));
            if (admin) all.addAll(List.of("set", "reload", "arenas"));
            for (String x : all) if (x.startsWith(a[0].toLowerCase())) out.add(x);
        } else if (a.length == 2 && (a[0].equalsIgnoreCase("kit") || a[0].equalsIgnoreCase("key"))) {
            if ("edit".startsWith(a[1].toLowerCase())) out.add("edit");
        } else if (admin && a[0].equalsIgnoreCase("set")) {
            if (a.length == 2) for (String x : List.of("player", "ffa", "lobby")) if (x.startsWith(a[1].toLowerCase())) out.add(x);
            if (a.length == 3 && a[1].equalsIgnoreCase("player")) for (String x : List.of("1", "2")) if (x.startsWith(a[2])) out.add(x);
            if (a.length == 3 && a[1].equalsIgnoreCase("ffa")) for (String x : List.of("spawn", "exit")) if (x.startsWith(a[2].toLowerCase())) out.add(x);
        }
        return out;
    }
}
