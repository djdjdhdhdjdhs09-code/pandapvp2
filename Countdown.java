package com.pandamc.pvp;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The premium countdown of ONE duel (every match has its own instance, so several arenas can run at the same time).
 * Title, sound, actionbar, bossbar and particles. Everything is read from config.yml (section "countdown").
 * It runs 4 times per second (every 5 ticks): the particles move smoothly, the text changes once per second.
 */
final class Countdown implements Listener {
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.builder().character('&').hexColors().build();

    private final PandaPvP pl;
    private final Match m;
    private final String mode;
    private final int total;
    private final Runnable onFinish;
    private int left;
    private int tick;
    private BossBar bar;
    private BukkitTask task;
    private boolean stopped;

    Countdown(PandaPvP pl, Match m, String mode, int total, Runnable onFinish) {
        this.pl = pl;
        this.m = m;
        this.mode = mode;
        this.total = Math.max(1, total);
        this.onFinish = onFinish;
    }

    private static Component c(String s) {
        return LEG.deserialize(s == null ? "" : s).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private List<Player> players() {
        List<Player> l = new ArrayList<>(2);
        for (UUID id : List.of(m.a, m.b)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) l.add(p);
        }
        return l;
    }

    private String rep(String s, int seconds) {
        return Cfg.rep(s, "%seconds%", String.valueOf(seconds), "%mode%", mode);
    }

    // ───────────── config helpers ─────────────
    private String stepStr(int n, String key, String def) {
        String d = pl.getConfig().getString("countdown.steps.default." + key, def);
        return pl.getConfig().getString("countdown.steps." + n + "." + key, d);
    }

    private double stepNum(int n, String key, double def) {
        double d = pl.getConfig().getDouble("countdown.steps.default." + key, def);
        return pl.getConfig().getDouble("countdown.steps." + n + "." + key, d);
    }

    private Title.Times times() {
        long in = Math.max(0, pl.getConfig().getLong("countdown.title-times.fade-in-ticks", 3)) * 50L;
        long stay = Math.max(0, pl.getConfig().getLong("countdown.title-times.stay-ticks", 14)) * 50L;
        long out = Math.max(0, pl.getConfig().getLong("countdown.title-times.fade-out-ticks", 3)) * 50L;
        return Title.Times.times(Duration.ofMillis(in), Duration.ofMillis(stay), Duration.ofMillis(out));
    }

    private static BossBar.Color barColor(String s) {
        try {
            return BossBar.Color.valueOf(s.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return BossBar.Color.WHITE;
        }
    }

    private static void play(Player p, String key, double vol, double pitch) {
        if (key == null || key.isEmpty()) return;
        p.playSound(p.getLocation(), key, (float) vol, (float) pitch);
    }

    /** A particle by its name in config ("dust", "flame", "end_rod", "explosion" ...). Unknown name = the fallback. */
    private static Particle particle(String name, Particle def) {
        if (name == null) return def;
        NamespacedKey k = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
        Particle p = k == null ? null : Registry.PARTICLE_TYPE.get(k);
        return p == null ? def : p;
    }

    private static Color color(String hex, Color def) {
        try {
            String h = hex.startsWith("#") ? hex.substring(1) : hex;
            return Color.fromRGB(Integer.parseInt(h, 16) & 0xFFFFFF);
        } catch (RuntimeException e) {
            return def;
        }
    }

    // ───────────── run ─────────────
    void start() {
        left = total;
        Bukkit.getPluginManager().registerEvents(this, pl);
        if (pl.getConfig().getBoolean("countdown.bossbar.enabled", true)) {
            bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
            for (Player p : players()) p.showBossBar(bar);
        }
        step(left);
        task = new BukkitRunnable() {
            @Override
            public void run() {
                tickOnce();
            }
        }.runTaskTimer(pl, 5L, 5L);
    }

    private void tickOnce() {
        if (stopped) return;
        if (m.phase != Match.Phase.COUNTDOWN) {
            stop();
            return;
        }
        tick++;
        if (tick % 4 == 0) {
            left--;
            if (left <= 0) {
                finish();
                return;
            }
            step(left);
        }
        effects();
    }

    /** One new second: title, subtitle, sound, actionbar and bossbar. */
    private void step(int n) {
        String title = rep(stepStr(n, "title", "&c&l%seconds%"), n);
        String sub = rep(stepStr(n, "subtitle", "&7%mode%"), n);
        String sound = stepStr(n, "sound", "");
        double vol = stepNum(n, "volume", 1.0);
        double pitch = stepNum(n, "pitch", 1.0);
        String ab = rep(pl.getConfig().getString("countdown.actionbar", "&c&lDUEL STARTING &8» &f%seconds% seconds"), n);
        for (Player p : players()) {
            p.showTitle(Title.title(c(title), c(sub), times()));
            play(p, sound, vol, pitch);
            if (!ab.isEmpty()) p.sendActionBar(c(ab));
        }
        if (bar != null) {
            bar.name(c(rep(pl.getConfig().getString("countdown.bossbar.title", "&c&lPANDA PVP &8| &fStarting in &e%seconds% &fseconds..."), n)));
            bar.progress(Math.max(0f, Math.min(1f, (float) n / total)));
            bar.color(barColor(stepStr(n, "bar-color", "RED")));
        }
    }

    /** Particles around both players: a turning ring of dust, flames at the feet and end rods above. */
    private void effects() {
        if (!pl.getConfig().getBoolean("countdown.particles.enabled", true)) return;
        for (Player p : players()) {
            World w = p.getWorld();
            Location base = p.getLocation();
            ConfigurationSection d = pl.getConfig().getConfigurationSection("countdown.particles.dust");
            if (d == null || d.getBoolean("enabled", true)) {
                int amt = d == null ? 10 : Math.max(0, Math.min(40, d.getInt("amount", 10)));
                double r = d == null ? 1.0 : d.getDouble("radius", 1.0);
                Particle type = particle(d == null ? "dust" : d.getString("type", "dust"), Particle.DUST);
                Object data = null;
                if (type.equals(Particle.DUST)) {
                    data = new Particle.DustOptions(color(d == null ? "FF0000" : d.getString("color", "FF0000"), Color.RED),
                            (float) (d == null ? 1.2 : d.getDouble("size", 1.2)));
                }
                for (int i = 0; i < amt; i++) {
                    double a = tick * 0.45 + i * (2 * Math.PI / Math.max(1, amt));
                    Location l = base.clone().add(Math.cos(a) * r, 0.1 + (i % 3) * 0.55, Math.sin(a) * r);
                    w.spawnParticle(type, l, 1, 0, 0, 0, 0, data);
                }
            }
            spread(w, base, "countdown.particles.flame", "flame", 2, 0.35, 0.1);
            spread(w, base, "countdown.particles.end-rod", "end_rod", 2, 0.4, 1.9);
        }
    }

    private void spread(World w, Location base, String path, String defType, int defAmount, double spread, double y) {
        ConfigurationSection s = pl.getConfig().getConfigurationSection(path);
        if (s != null && !s.getBoolean("enabled", true)) return;
        Particle type = particle(s == null ? defType : s.getString("type", defType), Particle.FLAME);
        int amt = s == null ? defAmount : Math.max(0, Math.min(60, s.getInt("amount", defAmount)));
        double sp = s == null ? spread : s.getDouble("spread", spread);
        if (amt == 0) return;
        w.spawnParticle(type, base.clone().add(0, y, 0), amt, sp, sp * 0.5, sp, 0.01);
    }

    /** The countdown is over: unlock the players (onFinish), then the big FIGHT effect. */
    private void finish() {
        if (stopped) return;
        stop();
        onFinish.run();
        String title = pl.getConfig().getString("countdown.fight.title", "&b&l⚔ FIGHT! ⚔");
        String sub = pl.getConfig().getString("countdown.fight.subtitle", "&fThe battle has started!");
        String ab = pl.getConfig().getString("countdown.fight.actionbar", "&b&l⚔ FIGHT! &7Good luck!");
        String sound = pl.getConfig().getString("countdown.fight.sound", "minecraft:entity.ender_dragon.growl");
        double vol = pl.getConfig().getDouble("countdown.fight.volume", 1.0);
        double pitch = pl.getConfig().getDouble("countdown.fight.pitch", 1.0);
        String sound2 = pl.getConfig().getString("countdown.fight.sound2", "minecraft:entity.player.levelup");
        for (Player p : players()) {
            p.showTitle(Title.title(c(title), c(sub), times()));
            play(p, sound, vol, pitch);
            play(p, sound2, vol, 1.0);
            if (!ab.isEmpty()) p.sendActionBar(c(ab));
            ConfigurationSection ex = pl.getConfig().getConfigurationSection("countdown.fight.explosion");
            if (ex == null || ex.getBoolean("enabled", true)) {
                Particle type = particle(ex == null ? "explosion" : ex.getString("type", "explosion"), Particle.EXPLOSION);
                int amt = ex == null ? 1 : Math.max(0, Math.min(20, ex.getInt("amount", 1)));
                p.getWorld().spawnParticle(type, p.getLocation().add(0, 1, 0), amt, 0.3, 0.3, 0.3, 0);
            }
            ConfigurationSection bu = pl.getConfig().getConfigurationSection("countdown.fight.burst");
            if (bu == null || bu.getBoolean("enabled", true)) {
                Particle type = particle(bu == null ? "end_rod" : bu.getString("type", "end_rod"), Particle.END_ROD);
                int amt = bu == null ? 30 : Math.max(0, Math.min(100, bu.getInt("amount", 30)));
                p.getWorld().spawnParticle(type, p.getLocation().add(0, 1, 0), amt, 0.5, 0.8, 0.5, 0.15);
            }
        }
    }

    /** Safe to call any number of times: stops the task, removes the bossbar and the listener. */
    void stop() {
        stopped = true;
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (bar != null) {
            for (Player p : players()) p.hideBossBar(bar);
            bar = null;
        }
        HandlerList.unregisterAll(this);
    }

    // ───────────── nobody touches anything during the countdown ─────────────
    private boolean mine(Player p) {
        return !stopped && m.phase == Match.Phase.COUNTDOWN && m.has(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent e) {
        if (mine(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUseEntity(PlayerInteractEntityEvent e) {
        if (mine(e.getPlayer())) e.setCancelled(true);
    }
}
