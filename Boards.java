package com.pandamc.pvp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Premium sidebars: LOBBY (in the practice world), DUEL (in a match) and FFA.
 * One repeating task looks at every online player and picks the right board.
 * Animated gradient title with a moving shine, no red numbers (when the server supports it).
 */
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
    private long frame = 0;

    Boards(PandaPvP pl) {
        this.pl = pl;
        reload();
        long ticks = Math.max(2L, yml.getLong("update-ticks", 5L));
        task = Bukkit.getScheduler().runTaskTimer(pl, this::tick, 20L, ticks);
    }

    void reload() {
        File f = new File(pl.getDataFolder(), "scoreboard.yml");
        if (!f.exists()) pl.saveResource("scoreboard.yml", false);
        yml = YamlConfiguration.loadConfiguration(f);
    }

    private boolean enabled() {
        return yml.getBoolean("enabled", true);
    }

    // ───────────── which board does a player get? ─────────────
    private String kindOf(Player p) {
        UUID id = p.getUniqueId();
        if (pl.game.matchOf(id) != null) return "duel";
        if (pl.ffa.has(id)) return "ffa";
        if (pl.game.inWorld(p) && yml.getBoolean("lobby.enabled", true)) return "lobby";
        return null;
    }

    /** Called when a match or FFA starts: show the board at once (the task would do it a moment later). */
    void add(Player p) {
        if (!enabled()) return;
        String kind = kindOf(p);
        if (kind == null) return;
        Board b = boards.get(p.getUniqueId());
        if (b == null) b = create(p);
        update(p, b, kind);
    }

    private Board create(Player p) {
        Board b = new Board();
        b.sb = Bukkit.getScoreboardManager().getNewScoreboard();
        b.obj = b.sb.registerNewObjective("pandapvp", Criteria.DUMMY, title());
        b.obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        hideNumbers(b.obj);
        boards.put(p.getUniqueId(), b);
        p.setScoreboard(b.sb);
        return b;
    }

    /** Hides the red score numbers. Done with reflection so the plugin still works if the API differs. */
    private static void hideNumbers(Objective o) {
        try {
            Class<?> nf = Class.forName("io.papermc.paper.scoreboard.numbers.NumberFormat");
            Object blank = nf.getMethod("blank").invoke(null);
            Objective.class.getMethod("numberFormat", nf).invoke(o, blank);
        } catch (Throwable ignored) {
            // numbers stay visible
        }
    }

    void remove(Player p) {
        Board b = boards.remove(p.getUniqueId());
        if (b != null && p.isOnline()) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    void shutdown() {
        if (task != null) task.cancel();
        task = null;
        for (UUID id : new ArrayList<>(boards.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) remove(p);
        }
        boards.clear();
    }

    private void tick() {
        frame++;
        if (!enabled()) {
            if (!boards.isEmpty()) {
                for (UUID id : new ArrayList<>(boards.keySet())) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) remove(p);
                }
                boards.clear();
            }
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            String kind = kindOf(p);
            Board b = boards.get(p.getUniqueId());
            if (kind == null) {
                if (b != null) remove(p);
                continue;
            }
            if (b == null) b = create(p);
            update(p, b, kind);
        }
        for (UUID id : new ArrayList<>(boards.keySet())) {
            if (Bukkit.getPlayer(id) == null) boards.remove(id);
        }
    }

    // ───────────── animated title ─────────────
    private static int hex(String s, int def) {
        try {
            return Integer.parseInt(s.replace("#", "").trim(), 16);
        } catch (Exception e) {
            return def;
        }
    }

    private static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private Component title() {
        String text = yml.getString("title.text", "PANDA PVP");
        int from = hex(yml.getString("title.from", "#ff3d6e"), 0xff3d6e);
        int to = hex(yml.getString("title.to", "#ffb347"), 0xffb347);
        boolean shine = yml.getBoolean("title.shine", true);
        int n = Math.max(1, text.length());
        double pos = shine ? (frame % (n + 8)) - 4 : -99;
        Component c = Component.empty();
        for (int i = 0; i < text.length(); i++) {
            double t = n <= 1 ? 0 : i / (double) (n - 1);
            int rgb = mix(from, to, t);
            double d = Math.abs(i - pos);
            if (d < 2.5) rgb = mix(rgb, 0xFFFFFF, (1 - d / 2.5) * 0.9);
            c = c.append(Component.text(String.valueOf(text.charAt(i)), TextColor.color(rgb)).decoration(TextDecoration.BOLD, true));
        }
        return c;
    }

    // ───────────── content ─────────────
    private static String time(long seconds) {
        return String.format("%02d:%02d", seconds / 60, seconds % 60);
    }

    private static String kd(int k, int d) {
        return String.valueOf(Math.round(k * 100.0 / Math.max(1, d)) / 100.0);
    }

    private void update(Player p, Board b, String kind) {
        UUID id = p.getUniqueId();
        List<String> raw = yml.getStringList(kind + ".lines");
        String key = pl.ffa.mode();
        String mode = pl.game.modeName(key);
        int wins = pl.stats.get(id, "wins");
        int losses = pl.stats.get(id, "losses");
        int kills = pl.stats.get(id, "kills");
        int deaths = pl.stats.get(id, "deaths");
        int fk = pl.stats.get(id, "ffa_kills");
        int fd = pl.stats.get(id, "ffa_deaths");
        String opponent = "-";
        String opponentPing = "0";
        String status = "";
        String clock = "00:00";
        Match m = pl.game.matchOf(id);
        if (m != null) {
            Player opp = Bukkit.getPlayer(m.other(id));
            if (opp != null) {
                opponent = opp.getName();
                opponentPing = String.valueOf(opp.getPing());
            }
            long secs = m.activeSince == 0 ? 0 : (System.currentTimeMillis() - m.activeSince) / 1000;
            clock = time(secs);
            status = m.phase == Match.Phase.COUNTDOWN ? "&eStarting" : m.phase == Match.Phase.ACTIVE ? "&aFighting" : "&7Ended";
            mode = pl.game.modeName(m.mode);
        }
        String[] kv = {
                "%player%", p.getName(),
                "%ping%", String.valueOf(p.getPing()),
                "%online%", String.valueOf(Bukkit.getOnlinePlayers().size()),
                "%ip%", yml.getString("server-ip", "panda.mcpc.ink"),
                "%mode%", mode,
                "%queue%", String.valueOf(pl.game.waiting(key)),
                "%fighting%", String.valueOf(pl.game.playing(key)),
                "%ffa%", String.valueOf(pl.ffa.count()),
                "%players%", String.valueOf(pl.ffa.count()),
                "%wins%", String.valueOf(wins),
                "%losses%", String.valueOf(losses),
                "%dkills%", String.valueOf(kills),
                "%ddeaths%", String.valueOf(deaths),
                "%dkd%", kd(kills, deaths),
                "%opponent%", opponent,
                "%opponent_ping%", opponentPing,
                "%status%", status,
                "%time%", clock,
                // in the FFA board these three mean the FFA numbers
                "%kills%", String.valueOf(kind.equals("ffa") ? fk : kills),
                "%deaths%", String.valueOf(kind.equals("ffa") ? fd : deaths),
                "%kd%", kind.equals("ffa") ? kd(fk, fd) : kd(kills, deaths),
                "%fkills%", String.valueOf(fk),
                "%fdeaths%", String.valueOf(fd),
                "%fkd%", kd(fk, fd)
        };
        List<String> entries = new ArrayList<>();
        for (int i = 0; i < raw.size() && i < 15; i++) {
            String line = Cfg.rep(raw.get(i), kv).replace('&', '\u00a7');
            entries.add(line + "\u00a7r".repeat(i)); // every entry of a sidebar must be unique
        }
        b.obj.displayName(title());
        if (entries.size() != b.entries.size()) {
            for (String old : b.entries) b.sb.resetScores(old);
            for (int i = 0; i < entries.size(); i++) b.obj.getScore(entries.get(i)).setScore(entries.size() - i);
        } else {
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).equals(b.entries.get(i))) continue;
                b.sb.resetScores(b.entries.get(i));
                b.obj.getScore(entries.get(i)).setScore(entries.size() - i);
            }
        }
        b.entries = entries;
    }
}
