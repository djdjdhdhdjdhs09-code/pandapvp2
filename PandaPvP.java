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
        gui = new Gui(this);
        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        getCommand("duel").setExecutor(this);
        getCommand("duel").setTabCompleter(this);
        getCommand("practice").setExecutor(this);
        getCommand("practice").setTabCompleter(this);
        getLogger().info("PANDA.pvp enabled. Practice world = '" + getConfig().getString("world", "spawn_practice")
                + "', arenas ready = " + game.validArenaCount());
    }

    @Override
    public void onDisable() {
        if (game != null) game.shutdown();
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
        if (!p.hasPermission("pandapvp.use")) {
            cfg.send(p, "no-permission");
            return true;
        }
        if (c.getName().equals("duel")) {
            gui.openDuel(p);
            return true;
        }
        String sub = a.length == 0 ? "info" : a[0].toLowerCase();
        switch (sub) {
            case "info", "help" -> cfg.send(p, "practice-info");
            case "kit", "key" -> {
                if (a.length >= 2 && !a[1].equalsIgnoreCase("edit")) cfg.send(p, "usage");
                else gui.openKitSelect(p);
            }
            case "leave" -> {
                if (game.isQueued(p.getUniqueId())) game.leaveQueue(p, false);
                else if (game.matchOf(p.getUniqueId()) != null) game.forfeit(p);
                else cfg.send(p, "not-in-queue");
            }
            case "stats" -> showStats(p);
            case "set" -> setCommand(p, a);
            case "reload" -> {
                if (!game.isAdmin(p)) {
                    cfg.send(p, "no-permission");
                    return true;
                }
                cfg.reload();
                kits.reload();
                game.reload();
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
        cfg.send(p, "stats", "%wins%", String.valueOf(wins), "%losses%", String.valueOf(losses),
                "%kills%", String.valueOf(kills), "%deaths%", String.valueOf(deaths), "%kd%", String.valueOf(kd));
    }

    /** /practice set player <1|2> [arena] */
    private void setCommand(Player p, String[] a) {
        if (!game.isAdmin(p)) {
            cfg.send(p, "no-permission");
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
        if (!c.getName().equals("practice")) return out;
        boolean admin = s instanceof Player p && game.isAdmin(p);
        if (a.length == 1) {
            List<String> all = new ArrayList<>(List.of("info", "kit", "stats", "leave"));
            if (admin) all.addAll(List.of("set", "reload", "arenas"));
            for (String x : all) if (x.startsWith(a[0].toLowerCase())) out.add(x);
        } else if (a.length == 2 && (a[0].equalsIgnoreCase("kit") || a[0].equalsIgnoreCase("key"))) {
            if ("edit".startsWith(a[1].toLowerCase())) out.add("edit");
        } else if (admin && a[0].equalsIgnoreCase("set")) {
            if (a.length == 2 && "player".startsWith(a[1].toLowerCase())) out.add("player");
            if (a.length == 3) for (String x : List.of("1", "2")) if (x.startsWith(a[2])) out.add(x);
        }
        return out;
    }
}
