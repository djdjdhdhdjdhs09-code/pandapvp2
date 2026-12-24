package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sidebar for players in a duel or in FFA. One task, only while somebody has a board. */
final class Boards {
    private static final class Board {
        Scoreboard sb;
        Objective obj;
        List<String> entries = new ArrayList<>();
    }

    private final PandaPvP pl;
    private final Map<UUID, Board> boards = new HashMap<>();
    private YamlConfiguration yml;
    private BukkitTask task;

    Boards(PandaPvP pl) {
        this.pl = pl;
        reload();
    }

    void reload() {
        File f = new File(pl.getDataFolder(), "scoreboard.yml");
        if (!f.exists()) pl.saveResource("scoreboard.yml", false);
        yml = YamlConfiguration.loadConfiguration(f);
    }

    private boolean enabled() {
        return yml.getBoolean("enabled", true);
    }

    void add(Player p) {
        if (!enabled()) return;
        Board b = boards.get(p.getUniqueId());
        if (b == null) {
            b = new Board();
            b.sb = Bukkit.getScoreboardManager().getNewScoreboard();
            b.obj = b.sb.registerNewObjective("pandapvp", Criteria.DUMMY, Cfg.c("PANDA PVP"));
            b.obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            boards.put(p.getUniqueId(), b);
        }
        p.setScoreboard(b.sb);
        update(p, b);
        if (task == null) {
            long ticks = Math.max(5L, yml.getLong("update-ticks", 20L));
            task = Bukkit.getScheduler().runTaskTimer(pl, this::tick, ticks, ticks);
        }
    }

    void remove(Player p) {
        Board b = boards.remove(p.getUniqueId());
        if (b != null && p.isOnline()) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        if (boards.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }

    void shutdown() {
        for (UUID id : new ArrayList<>(boards.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) remove(p);
        }
        boards.clear();
        if (task != null) task.cancel();
        task = null;
    }

    private void tick() {
        for (UUID id : new ArrayList<>(boards.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Board b = boards.get(id);
            if (p == null || b == null) {
                boards.remove(id);
                continue;
            }
            update(p, b);
        }
        if (boards.isEmpty() && task != null) {
            task.cancel();
            task = null;
        }
    }

    private static String time(long seconds) {
        return String.format("%02d:%02d", seconds / 60, seconds % 60);
    }

    private void update(Player p, Board b) {
        UUID id = p.getUniqueId();
        String title;
        List<String> raw;
        Match m = pl.game.matchOf(id);
        String[] kv;
        if (m != null) {
            Player opp = Bukkit.getPlayer(m.other(id));
            long secs = m.activeSince == 0 ? 0 : (System.currentTimeMillis() - m.activeSince) / 1000;
            String status = m.phase == Match.Phase.COUNTDOWN ? "&eStarting" : m.phase == Match.Phase.ACTIVE ? "&aFighting" : "&7Ended";
            title = yml.getString("duel.title", "&c&lPANDA PVP");
            raw = yml.getStringList("duel.lines");
            kv = new String[]{"%mode%", pl.game.modeName(m.mode), "%opponent%", opp == null ? "-" : opp.getName(),
                    "%status%", status, "%time%", time(secs)};
        } else if (pl.ffa.has(id)) {
            int k = pl.stats.get(id, "ffa_kills");
            int d = pl.stats.get(id, "ffa_deaths");
            double kd = Math.round(k * 100.0 / Math.max(1, d)) / 100.0;
            title = yml.getString("ffa.title", "&c&lPANDA PVP");
            raw = yml.getStringList("ffa.lines");
            kv = new String[]{"%players%", String.valueOf(pl.ffa.count()), "%kills%", String.valueOf(k),
                    "%deaths%", String.valueOf(d), "%kd%", String.valueOf(kd)};
        } else {
            remove(p);
            return;
        }
        List<String> entries = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            String line = Cfg.rep(raw.get(i), kv).replace('&', '\u00a7');
            // every entry of a sidebar must be unique
            entries.add(line + "\u00a7r".repeat(i));
        }
        b.obj.displayName(Cfg.c(title));
        if (!entries.equals(b.entries)) {
            for (String old : b.entries) b.sb.resetScores(old);
            for (int i = 0; i < entries.size(); i++) b.obj.getScore(entries.get(i)).setScore(entries.size() - i);
            b.entries = entries;
        }
    }
}
