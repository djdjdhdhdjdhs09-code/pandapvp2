package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** FFA: everybody fights everybody in one arena. Kills and deaths are counted, death = respawn at the FFA spawn. */
final class Ffa {
    private final PandaPvP pl;
    private final Set<UUID> players = new LinkedHashSet<>();
    private final Map<UUID, PlayerState> saved = new HashMap<>();
    private final Map<UUID, UUID> lastHitBy = new HashMap<>();
    private final Map<UUID, Long> lastHitAt = new HashMap<>();
    private final Set<UUID> respawning = new HashSet<>();
    private Arena.Pos spawn;
    private Arena.Pos exit;

    Ffa(PandaPvP pl) {
        this.pl = pl;
        reload();
    }

    void reload() {
        spawn = readPos("ffa.spawn");
        exit = readPos("ffa.exit");
    }

    private Arena.Pos readPos(String path) {
        ConfigurationSection s = pl.game.arenaStore().y.getConfigurationSection(path);
        if (s == null || s.getString("world") == null) return null;
        return new Arena.Pos(s.getString("world"), s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    /** which = "spawn" or "exit" */
    void set(String which, Location l) {
        Arena.Pos pos = Arena.Pos.of(l);
        String path = "ffa." + which;
        Store st = pl.game.arenaStore();
        st.y.set(path + ".world", pos.world());
        st.y.set(path + ".x", pos.x());
        st.y.set(path + ".y", pos.y());
        st.y.set(path + ".z", pos.z());
        st.y.set(path + ".yaw", (double) pos.yaw());
        st.y.set(path + ".pitch", (double) pos.pitch());
        st.save();
        if (which.equals("spawn")) spawn = pos;
        else exit = pos;
    }

    String world() {
        return spawn == null ? null : spawn.world();
    }

    boolean ready() {
        return spawn != null && spawn.toLoc() != null;
    }

    boolean has(UUID id) {
        return players.contains(id);
    }

    boolean isRespawning(UUID id) {
        return respawning.contains(id);
    }

    int count() {
        return players.size();
    }

    List<UUID> list() {
        return new ArrayList<>(players);
    }

    String mode() {
        for (String m : pl.game.modes()) return m;
        return "spear_mace";
    }

    // ───────────── join / leave ─────────────
    void join(Player p) {
        UUID id = p.getUniqueId();
        if (!pl.game.inWorld(p)) {
            pl.cfg.send(p, "not-in-world");
            return;
        }
        if (players.contains(id)) {
            pl.cfg.send(p, "already-in-ffa");
            return;
        }
        if (pl.game.isQueued(id) || pl.game.matchOf(id) != null) {
            pl.cfg.send(p, "already-in-match");
            return;
        }
        if (!ready()) {
            pl.cfg.send(p, "ffa-not-ready");
            return;
        }
        if (players.size() >= Math.max(2, pl.getConfig().getInt("ffa.max-players", 30))) {
            pl.cfg.send(p, "ffa-full");
            return;
        }
        pl.items.removeLobby(p);
        p.closeInventory();
        PlayerState st = PlayerState.capture(p);
        saved.put(id, st);
        Store rec = pl.game.recovery();
        st.write(rec.y, id.toString());
        rec.save();
        players.add(id);
        p.teleport(spawn.toLoc());      // teleport first, then the kit
        prepare(p);
        pl.boards.add(p);
        pl.cfg.sound(p, "match-found");
        pl.cfg.send(p, "ffa-joined", "%players%", String.valueOf(players.size()));
        for (UUID other : players) {
            Player o = Bukkit.getPlayer(other);
            if (o != null && !o.equals(p)) pl.cfg.send(o, "ffa-player-joined", "%player%", p.getName(), "%players%", String.valueOf(players.size()));
        }
    }

    /** Leave and get the old inventory and location back. */
    void leave(Player p, boolean message) {
        leave(p, message, false);
    }

    /** toLobby = go to the /practice set lobby point (if set) instead of the old location. */
    void leave(Player p, boolean message, boolean toLobby) {
        UUID id = p.getUniqueId();
        if (!players.remove(id)) return;
        respawning.remove(id);
        lastHitBy.remove(id);
        lastHitAt.remove(id);
        PlayerState st = saved.remove(id);
        Location lobby = toLobby ? pl.game.lobbyLoc() : null;
        if (st != null) {
            st.restore(p, lobby);
            if (lobby == null && st.location() == null && exit != null && exit.toLoc() != null) p.teleport(exit.toLoc());
        } else if (lobby != null) {
            p.teleport(lobby);
        } else if (exit != null && exit.toLoc() != null) {
            p.teleport(exit.toLoc());
        }
        Store rec = pl.game.recovery();
        rec.y.set(id.toString(), null);
        rec.save();
        if (pl.game.inWorld(p)) pl.items.giveLobby(p);
        if (message) pl.cfg.send(p, "ffa-left");
    }

    void onQuit(Player p) {
        leave(p, false);
    }

    void shutdown() {
        for (UUID id : new ArrayList<>(players)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) leave(p, false);
        }
        players.clear();
        saved.clear();
    }

    private void prepare(Player p) {
        p.setGameMode(GameMode.SURVIVAL);
        for (var e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        pl.kits.apply(p, mode());
        p.setFireTicks(0);
        p.setFallDistance(0);
        try {
            p.setHealth(20.0);
        } catch (IllegalArgumentException ignored) {
            // keep current health
        }
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setNoDamageTicks(40);
    }

    // ───────────── combat ─────────────
    void noteHit(Player victim, Player attacker) {
        lastHitBy.put(victim.getUniqueId(), attacker.getUniqueId());
        lastHitAt.put(victim.getUniqueId(), System.currentTimeMillis());
    }

    /** Lethal damage (cancelled by the listener) or a real death: count it and respawn. */
    void onLethal(Player victim) {
        UUID id = victim.getUniqueId();
        if (!players.contains(id) || respawning.contains(id)) return;
        pl.stats.add(id, victim.getName(), "ffa_deaths");
        UUID kid = lastHitBy.remove(id);
        Long at = lastHitAt.remove(id);
        Player killer = null;
        if (kid != null && at != null && System.currentTimeMillis() - at < 15000L && players.contains(kid) && !kid.equals(id)) {
            killer = Bukkit.getPlayer(kid);
        }
        if (killer != null) {
            pl.stats.add(kid, killer.getName(), "ffa_kills");
            pl.cfg.sound(killer, "victory");
        }
        pl.stats.save();
        for (UUID other : players) {
            Player o = Bukkit.getPlayer(other);
            if (o == null) continue;
            if (killer != null) pl.cfg.send(o, "ffa-kill", "%victim%", victim.getName(), "%killer%", killer.getName());
            else pl.cfg.send(o, "ffa-death", "%victim%", victim.getName());
        }
        if (pl.game.lobbyLoc() != null) {
            // lobby point is set: a death in FFA sends the player to the lobby, the PvP kit is gone
            pl.cfg.title(victim, pl.cfg.first("ffa-died-title"), "");
            leave(victim, false, true);
            return;
        }
        respawn(victim);
    }

    void respawn(Player p) {
        UUID id = p.getUniqueId();
        if (!players.contains(id) || respawning.contains(id)) return;
        long delay = Math.max(0L, pl.getConfig().getLong("ffa.respawn-delay-ticks", 40L));
        try {
            p.setHealth(20.0);
        } catch (IllegalArgumentException ignored) {
            // keep current health
        }
        p.setFireTicks(0);
        p.setFallDistance(0);
        if (!ready()) return;
        if (delay <= 0) {
            p.teleport(spawn.toLoc());
            prepare(p);
            return;
        }
        respawning.add(id);
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(spawn.toLoc());
        pl.cfg.title(p, pl.cfg.first("ffa-died-title"), pl.cfg.first("ffa-died-subtitle"));
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            respawning.remove(id);
            if (!players.contains(id) || !p.isOnline()) return;
            p.teleport(spawn.toLoc());
            prepare(p);
        }, delay);
    }

    /** Outside the configured radius around the FFA spawn? */
    boolean outside(Location to) {
        double r = pl.getConfig().getDouble("ffa.radius", 0);
        if (r <= 0 || !ready()) return false;
        Location c = spawn.toLoc();
        if (c == null || c.getWorld() != to.getWorld()) return true;
        double dx = c.getX() - to.getX();
        double dz = c.getZ() - to.getZ();
        return dx * dx + dz * dz > r * r;
    }
}
