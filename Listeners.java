package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;

import java.util.List;
import java.util.UUID;

final class Listeners implements Listener {
    private final PandaPvP pl;

    Listeners(PandaPvP pl) {
        this.pl = pl;
    }

    private Game g() {
        return pl.game;
    }

    // ───────────── join / quit / worlds ─────────────
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (!p.isOnline()) return;
            g().recoverIfNeeded(p);
            if (g().inWorld(p) && g().matchOf(p.getUniqueId()) == null) pl.items.giveLobby(p);
        }, 10L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        g().onQuit(e.getPlayer());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        Match m = g().matchOf(id);
        if (m != null) {
            if (m.phase != Match.Phase.ENDED) {
                Arena.Pos pos = m.a.equals(id) ? m.arena.p1 : m.arena.p2;
                if (pos == null || !pos.world().equals(p.getWorld().getName())) g().forfeit(p);
            }
            return;
        }
        String practice = pl.getConfig().getString("world", "spawn_practice");
        if (p.getWorld().getName().equals(practice)) {
            Bukkit.getScheduler().runTaskLater(pl, () -> {
                if (p.isOnline() && g().inWorld(p) && g().matchOf(id) == null) pl.items.ensure(p, g().isQueued(id));
            }, 10L);
        } else if (e.getFrom().getName().equals(practice)) {
            g().leaveQueue(p, true);
            Bukkit.getScheduler().runTaskLater(pl, () -> {
                if (p.isOnline() && !g().inWorld(p)) pl.items.removeLobby(p);
            }, 2L);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (p.isOnline() && g().inWorld(p) && g().matchOf(p.getUniqueId()) == null) pl.items.ensure(p, g().isQueued(p.getUniqueId()));
        }, 10L);
    }

    // ───────────── lobby items ─────────────
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        String tag = pl.items.tag(e.getItem());
        if (tag == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!g().inWorld(p) || g().matchOf(p.getUniqueId()) != null) {
            // a lobby item somewhere else is junk: remove it for normal players
            if (!g().isAdmin(p)) pl.items.removeLobby(p);
            return;
        }
        switch (tag) {
            case "duel" -> pl.gui.openDuel(p);
            case "kit" -> pl.gui.openKitSelect(p);
            case "leave" -> g().leaveQueue(p, false);
            default -> {
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Inventory top = e.getView().getTopInventory();
        if (top.getHolder() instanceof Gui.GuiHolder h) {
            int raw = e.getRawSlot();
            boolean topClick = raw >= 0 && raw < top.getSize();
            if (h.type.equals("kiteditor")) {
                if (!topClick) {
                    e.setCancelled(true);
                    return;
                }
                if (raw >= 36) {
                    e.setCancelled(true);
                    pl.gui.editorClick(p, h, raw);
                    return;
                }
                ClickType t = e.getClick();
                if (t != ClickType.LEFT && t != ClickType.RIGHT) e.setCancelled(true);
                return;
            }
            e.setCancelled(true);
            if (topClick) pl.gui.click(p, h, raw);
            return;
        }
        if (g().inWorld(p) && g().matchOf(p.getUniqueId()) == null && !g().isAdmin(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getView().getTopInventory().getHolder() instanceof Gui.GuiHolder) {
            e.setCancelled(true);
            return;
        }
        if (g().inWorld(p) && g().matchOf(p.getUniqueId()) == null && !g().isAdmin(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        if (e.getView().getTopInventory().getHolder() instanceof Gui.GuiHolder) {
            p.setItemOnCursor(null); // anything on the cursor came from a menu: never hand it out
        }
        Bukkit.getScheduler().runTask(pl, () -> {
            if (p.isOnline() && g().inWorld(p) && g().matchOf(p.getUniqueId()) == null) pl.items.ensure(p, g().isQueued(p.getUniqueId()));
        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        if (g().matchOf(p.getUniqueId()) != null || (g().inWorld(p) && !g().isAdmin(p))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (g().inWorld(p) && g().matchOf(p.getUniqueId()) == null && !g().isAdmin(p)) e.setCancelled(true);
    }

    // ───────────── blocks ─────────────
    @EventHandler(priority = EventPriority.HIGH)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (g().matchOf(p.getUniqueId()) != null || (g().inWorld(p) && !g().isAdmin(p))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (g().matchOf(p.getUniqueId()) != null || (g().inWorld(p) && !g().isAdmin(p))) e.setCancelled(true);
    }

    // ───────────── combat: strict 1v1 ─────────────
    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        Entity d = e.getDamager();
        if (d instanceof Player pp) attacker = pp;
        else if (d instanceof Projectile pr && pr.getShooter() instanceof Player sp) attacker = sp;
        if (attacker == null) return;
        Match mv = g().matchOf(victim.getUniqueId());
        Match ma = g().matchOf(attacker.getUniqueId());
        if (mv == null && ma == null) {
            if (g().inWorld(victim)) e.setCancelled(true); // no PvP in the lobby
            return;
        }
        if (mv == null || ma == null || mv != ma) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Match m = g().matchOf(p.getUniqueId());
        if (m == null) return;
        if (m.phase != Match.Phase.ACTIVE) {
            e.setCancelled(true);
            return;
        }
        if (p.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
            g().onKill(m, p.getUniqueId());
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Match m = g().matchOf(p.getUniqueId());
        if (m == null) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        e.deathMessage(null);
        if (m.phase != Match.Phase.ENDED) g().onKill(m, p.getUniqueId());
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (p.isOnline() && p.isDead()) p.spigot().respawn();
        }, 2L);
    }

    // ───────────── movement / commands / teleports ─────────────
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom();
        Location to = e.getTo();
        if (to == null) return;
        Player p = e.getPlayer();
        Match m = g().matchOf(p.getUniqueId());
        if (m != null) {
            if (m.phase == Match.Phase.COUNTDOWN && (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY())) {
                Location l = from.clone();
                l.setYaw(to.getYaw());
                l.setPitch(to.getPitch());
                e.setTo(l);
            }
            return;
        }
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) return;
        if (g().isAdmin(p)) return;
        if (!g().inBarrier(from) && g().inBarrier(to)) {
            e.setCancelled(true);
            pl.cfg.send(p, "arena-barrier");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (g().matchOf(p.getUniqueId()) == null || g().isAdmin(p)) return;
        String msg = e.getMessage().length() > 1 ? e.getMessage().substring(1).trim().toLowerCase() : "";
        String cmd = msg.split("\\s+")[0];
        if (cmd.contains(":")) cmd = cmd.substring(cmd.indexOf(':') + 1);
        List<String> allowed = pl.getConfig().getStringList("match-allowed-commands");
        if (!allowed.contains(cmd)) {
            e.setCancelled(true);
            pl.cfg.send(p, "command-blocked");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (g().matchOf(p.getUniqueId()) == null || g().isAdmin(p)) return;
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND) e.setCancelled(true);
    }
}
