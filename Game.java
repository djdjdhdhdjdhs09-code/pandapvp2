package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Queues, arenas and matches. Everything here runs on the main thread. */
final class Game {
    private final PandaPvP pl;
    private final Map<String, LinkedHashSet<UUID>> queues = new LinkedHashMap<>();
    private final Map<UUID, String> queued = new HashMap<>();
    private final Map<UUID, Match> matches = new HashMap<>();
    private final Map<String, Arena> arenas = new LinkedHashMap<>();
    private final Set<Match> active = new LinkedHashSet<>();
    private final Store arenaStore;
    private final Store recovery;
    private Arena.Pos lobby;

    Game(PandaPvP pl) {
        this.pl = pl;
        this.arenaStore = new Store(pl, "arenas.yml");
        this.recovery = new Store(pl, "recovery.yml");
        reload();
    }

    void reload() {
        ConfigurationSection s = pl.getConfig().getConfigurationSection("modes");
        if (s != null) for (String id : s.getKeys(false)) queues.computeIfAbsent(id, k -> new LinkedHashSet<>());
        lobby = readPos(arenaStore.y.getConfigurationSection("lobby"));
        ConfigurationSection as = arenaStore.y.getConfigurationSection("arenas");
        if (as == null) return;
        for (String id : as.getKeys(false)) {
            Arena a = arenas.computeIfAbsent(id, Arena::new);
            a.p1 = readPos(as.getConfigurationSection(id + ".p1"));
            a.p2 = readPos(as.getConfigurationSection(id + ".p2"));
        }
    }

    private Arena.Pos readPos(ConfigurationSection s) {
        if (s == null || s.getString("world") == null) return null;
        return new Arena.Pos(s.getString("world"), s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    /** The "death / end of match" point set with /practice set lobby (null = not set). */
    Location lobbyLoc() {
        return lobby == null ? null : lobby.toLoc();
    }

    void setLobby(Location l) {
        lobby = Arena.Pos.of(l);
        arenaStore.y.set("lobby.world", lobby.world());
        arenaStore.y.set("lobby.x", lobby.x());
        arenaStore.y.set("lobby.y", lobby.y());
        arenaStore.y.set("lobby.z", lobby.z());
        arenaStore.y.set("lobby.yaw", (double) lobby.yaw());
        arenaStore.y.set("lobby.pitch", (double) lobby.pitch());
        arenaStore.save();
    }

    Store recovery() {
        return recovery;
    }

    Store arenaStore() {
        return arenaStore;
    }

    // ───────────── state questions ─────────────
    boolean inWorld(Player p) {
        return p.getWorld().getName().equals(pl.getConfig().getString("world", "spawn_practice"));
    }

    boolean isAdmin(Player p) {
        return p.isOp() || p.hasPermission("pandapvp.admin");
    }

    List<String> modes() {
        return new ArrayList<>(queues.keySet());
    }

    boolean queuedIn(UUID id, String mode) {
        return mode.equals(queued.get(id));
    }

    boolean isQueued(UUID id) {
        return queued.containsKey(id);
    }

    Match matchOf(UUID id) {
        return matches.get(id);
    }

    int waiting(String mode) {
        Set<UUID> q = queues.get(mode);
        return q == null ? 0 : q.size();
    }

    int matchCount(String mode) {
        int n = 0;
        for (Match m : active) if (m.mode.equals(mode)) n++;
        return n;
    }

    int playing(String mode) {
        return matchCount(mode) * 2;
    }

    int validArenaCount() {
        int n = 0;
        for (Arena a : arenas.values()) if (a.valid()) n++;
        return n;
    }

    int freeArenaCount() {
        int n = 0;
        for (Arena a : arenas.values()) if (a.valid() && !a.busy()) n++;
        return n;
    }

    private Arena freeArena() {
        for (Arena a : arenas.values()) if (a.valid() && !a.busy()) return a;
        return null;
    }

    /** True when the location is inside the protected circle of a running match. */
    boolean inBarrier(Location l) {
        double r = pl.getConfig().getDouble("arena-barrier-radius", 0);
        if (r <= 0 || active.isEmpty()) return false;
        for (Match m : active) {
            Location c = m.arena.center();
            if (c == null || c.getWorld() != l.getWorld()) continue;
            if (c.distanceSquared(l) <= r * r) return true;
        }
        return false;
    }

    String arenaInfo() {
        StringBuilder sb = new StringBuilder();
        for (Arena a : arenas.values()) {
            sb.append("&7- &f").append(a.id).append(" &8| ")
                    .append(a.valid() ? "&aready" : "&cnot ready (p1=" + (a.p1 != null) + ", p2=" + (a.p2 != null) + ")")
                    .append(a.busy() ? " &8| &cbusy" : "").append('\n');
        }
        return sb.length() == 0 ? "&7No arena yet." : sb.toString().trim();
    }

    // ───────────── arenas ─────────────
    void setSpawn(String id, int n, Location l) {
        Arena a = arenas.computeIfAbsent(id, Arena::new);
        Arena.Pos pos = Arena.Pos.of(l);
        if (n == 1) a.p1 = pos;
        else a.p2 = pos;
        String path = "arenas." + id + ".p" + n;
        arenaStore.y.set(path + ".world", pos.world());
        arenaStore.y.set(path + ".x", pos.x());
        arenaStore.y.set(path + ".y", pos.y());
        arenaStore.y.set(path + ".z", pos.z());
        arenaStore.y.set(path + ".yaw", (double) pos.yaw());
        arenaStore.y.set(path + ".pitch", (double) pos.pitch());
        arenaStore.save();
    }

    // ───────────── queue ─────────────
    void joinQueue(Player p, String mode) {
        UUID id = p.getUniqueId();
        if (!queues.containsKey(mode)) return;
        if (!inWorld(p)) {
            pl.cfg.send(p, "not-in-world");
            return;
        }
        if (matches.containsKey(id)) {
            pl.cfg.send(p, "already-in-match");
            return;
        }
        if (pl.ffa.has(id)) {
            pl.cfg.send(p, "already-in-ffa");
            return;
        }
        if (queued.containsKey(id)) {
            pl.cfg.send(p, "already-queued");
            return;
        }
        if (validArenaCount() == 0) {
            pl.cfg.send(p, "arena-not-ready");
            return;
        }
        queues.get(mode).add(id);
        queued.put(id, mode);
        p.closeInventory();
        pl.items.giveQueue(p);
        pl.cfg.sound(p, "queue-join");
        pl.cfg.send(p, "queue-joined", "%mode%", modeName(mode), "%waiting%", String.valueOf(waiting(mode)), "%fighting%", String.valueOf(playing(mode)));
        tryMatch(mode);
    }

    /** Leave the queue. Returns false when the player was not queued. */
    boolean leaveQueue(Player p, boolean silent) {
        String mode = queued.remove(p.getUniqueId());
        if (mode == null) return false;
        Set<UUID> q = queues.get(mode);
        if (q != null) q.remove(p.getUniqueId());
        if (p.isOnline() && inWorld(p)) pl.items.giveLobby(p);
        if (!silent) {
            pl.cfg.sound(p, "queue-leave");
            pl.cfg.send(p, "queue-left");
        }
        return true;
    }

    String modeName(String mode) {
        return pl.getConfig().getString("modes." + mode + ".short-name", mode.toUpperCase());
    }

    private void tryMatch(String mode) {
        Set<UUID> q = queues.get(mode);
        if (q == null) return;
        while (q.size() >= 2) {
            Arena ar = freeArena();
            if (ar == null) return;
            Iterator<UUID> it = q.iterator();
            UUID a = it.next();
            UUID b = it.next();
            Player pa = Bukkit.getPlayer(a);
            Player pb = Bukkit.getPlayer(b);
            if (pa == null || !pa.isOnline()) {
                q.remove(a);
                queued.remove(a);
                continue;
            }
            if (pb == null || !pb.isOnline()) {
                q.remove(b);
                queued.remove(b);
                continue;
            }
            q.remove(a);
            q.remove(b);
            queued.remove(a);
            queued.remove(b);
            startMatch(mode, ar, pa, pb);
        }
    }

    private void tryAll() {
        for (String m : new ArrayList<>(queues.keySet())) tryMatch(m);
    }

    // ───────────── match ─────────────
    private void startMatch(String mode, Arena ar, Player pa, Player pb) {
        Match m = new Match(mode, ar, pa.getUniqueId(), pb.getUniqueId());
        ar.current = m;
        active.add(m);
        matches.put(m.a, m);
        matches.put(m.b, m);
        Player[] ps = {pa, pb};
        for (Player p : ps) {
            pl.items.removeLobby(p);
            p.closeInventory();
            PlayerState st = PlayerState.capture(p);
            m.saved.put(p.getUniqueId(), st);
            st.write(recovery.y, p.getUniqueId().toString());
        }
        recovery.save();
        for (int i = 0; i < 2; i++) {
            Player p = ps[i];
            p.teleport(ar.spawn(i + 1));          // teleport first, then the kit
            p.setGameMode(GameMode.SURVIVAL);
            for (var e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
            pl.kits.apply(p, mode);
            p.setFireTicks(0);
            p.setFallDistance(0);
            try {
                p.setHealth(20.0);
            } catch (IllegalArgumentException ignored) {
                // keep current health
            }
            p.setFoodLevel(20);
            p.setSaturation(20f);
            p.setLevel(0);
            p.setExp(0f);
            pl.cfg.sound(p, "match-found");
            pl.cfg.send(p, "match-found", "%mode%", modeName(mode), "%opponent%", ps[1 - i].getName());
            pl.boards.add(p);
        }
        final int countdown = Math.max(1, pl.getConfig().getInt("countdown", 5));
        final int duration = pl.getConfig().getInt("match-duration", 300);
        m.task = new BukkitRunnable() {
            int cd = countdown;
            int left = duration;

            @Override
            public void run() {
                if (m.phase == Match.Phase.COUNTDOWN) {
                    if (cd > 0) {
                        for (UUID id : List.of(m.a, m.b)) {
                            Player p = Bukkit.getPlayer(id);
                            if (p == null) continue;
                            pl.cfg.title(p, pl.cfg.first("countdown-title", "%seconds%", String.valueOf(cd)),
                                    pl.cfg.first("countdown-subtitle", "%mode%", modeName(mode)));
                            pl.cfg.sound(p, "countdown");
                        }
                        cd--;
                        return;
                    }
                    m.phase = Match.Phase.ACTIVE;
                    m.activeSince = System.currentTimeMillis();
                    for (UUID id : List.of(m.a, m.b)) {
                        Player p = Bukkit.getPlayer(id);
                        if (p == null) continue;
                        pl.cfg.title(p, pl.cfg.first("fight-title"), pl.cfg.first("fight-subtitle"));
                        pl.cfg.sound(p, "fight");
                    }
                    return;
                }
                if (m.phase == Match.Phase.ACTIVE) {
                    if (duration > 0 && --left <= 0) end(m, null, "timeout");
                    return;
                }
                cancel();
            }
        }.runTaskTimer(pl, 0L, 20L);
    }

    /** winner == null means a draw. */
    void end(Match m, UUID winner, String reason) {
        if (m.phase == Match.Phase.ENDED) return;
        m.phase = Match.Phase.ENDED;
        if (m.task != null) m.task.cancel();
        Player w = winner == null ? null : Bukkit.getPlayer(winner);
        UUID loserId = winner == null ? null : m.other(winner);
        Player l = loserId == null ? null : Bukkit.getPlayer(loserId);
        if (winner != null) {
            String wn = w != null ? w.getName() : "?";
            String ln = l != null ? l.getName() : "?";
            pl.stats.add(winner, wn, "wins");
            pl.stats.add(winner, wn, "kills");
            pl.stats.add(loserId, ln, "losses");
            pl.stats.add(loserId, ln, "deaths");
            pl.stats.save();
            if (w != null) {
                pl.cfg.title(w, pl.cfg.first("victory-title"), pl.cfg.first("victory-subtitle", "%opponent%", ln));
                pl.cfg.send(w, "victory", "%opponent%", ln);
                pl.cfg.sound(w, "victory");
            }
            if (l != null) {
                pl.cfg.title(l, pl.cfg.first("defeat-title"), pl.cfg.first("defeat-subtitle", "%opponent%", wn));
                pl.cfg.send(l, "defeat", "%opponent%", wn);
                pl.cfg.sound(l, "defeat");
            }
        } else {
            for (UUID id : List.of(m.a, m.b)) {
                Player p = Bukkit.getPlayer(id);
                if (p == null) continue;
                pl.cfg.title(p, pl.cfg.first("draw-title"), pl.cfg.first("draw-subtitle"));
                pl.cfg.send(p, "draw");
            }
        }
        boolean bothOnline = w != null && l != null && w.isOnline() && l.isOnline();
        long delay = bothOnline ? pl.getConfig().getLong("end-delay-ticks", 60L) : 0L;
        if (winner == null) delay = Math.min(delay, 20L);
        if (delay > 0) Bukkit.getScheduler().runTaskLater(pl, () -> finish(m), delay);
        else finish(m);
    }

    private void finish(Match m) {
        for (UUID id : List.of(m.a, m.b)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) restoreOne(m, p);
            matches.remove(id, m);
        }
        m.arena.current = null;
        active.remove(m);
        tryAll();
    }

    /** Put one player back (once). Works for dead players too. */
    void restoreOne(Match m, Player p) {
        UUID id = p.getUniqueId();
        PlayerState st = m.saved.get(id);
        if (st == null || !m.restored.add(id)) return;
        Runnable r = () -> {
            st.restore(p, lobbyLoc());   // lobby point if set, else the old location
            recovery.y.set(id.toString(), null);
            recovery.save();
            if (inWorld(p)) pl.items.giveLobby(p);
        };
        if (p.isDead()) {
            p.spigot().respawn();
            Bukkit.getScheduler().runTaskLater(pl, r, 2L);
        } else {
            r.run();
        }
    }

    // ───────────── events from the listeners ─────────────
    /** Lethal damage during an active match (cancelled by the listener): the other player wins. */
    void onKill(Match m, UUID loser) {
        end(m, m.other(loser), "kill");
    }

    void onQuit(Player p) {
        UUID id = p.getUniqueId();
        leaveQueue(p, true);
        Match m = matches.get(id);
        if (m == null) return;
        if (m.phase != Match.Phase.ENDED) end(m, m.other(id), "quit");
        restoreOne(m, p);
        matches.remove(id, m);
    }

    /** /practice leave or a world change during a match = the player gives up. */
    void forfeit(Player p) {
        Match m = matches.get(p.getUniqueId());
        if (m != null && m.phase != Match.Phase.ENDED) end(m, m.other(p.getUniqueId()), "forfeit");
    }

    /** A player whose state is still in recovery.yml (crash / forced stop) gets everything back. */
    void recoverIfNeeded(Player p) {
        String path = p.getUniqueId().toString();
        if (matches.containsKey(p.getUniqueId())) return;
        PlayerState st = PlayerState.read(recovery.y, path);
        if (st == null) return;
        st.restore(p);
        recovery.y.set(path, null);
        recovery.save();
        pl.cfg.send(p, "recovered");
        if (inWorld(p)) pl.items.giveLobby(p);
    }

    /** Server stop or plugin disable: nobody stays in a half finished duel. */
    void shutdown() {
        for (Match m : new ArrayList<>(active)) {
            if (m.task != null) m.task.cancel();
            m.phase = Match.Phase.ENDED;
            for (UUID id : List.of(m.a, m.b)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline() && !p.isDead()) restoreOne(m, p);
            }
            m.arena.current = null;
        }
        active.clear();
        matches.clear();
        queues.values().forEach(Set::clear);
        queued.clear();
    }
}
