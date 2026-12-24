package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Everything of a player that a duel changes, so it can be put back safely. */
final class PlayerState {
    ItemStack[] contents;
    String world;
    double x, y, z;
    float yaw, pitch;
    double health;
    int food;
    float saturation;
    int level;
    float exp;
    GameMode gameMode = GameMode.SURVIVAL;
    List<PotionEffect> effects = new ArrayList<>();

    static PlayerState capture(Player p) {
        PlayerState s = new PlayerState();
        PlayerInventory inv = p.getInventory();
        ItemStack[] c = inv.getContents();
        s.contents = new ItemStack[c.length];
        for (int i = 0; i < c.length; i++) s.contents[i] = c[i] == null ? null : c[i].clone();
        Location l = p.getLocation();
        s.world = l.getWorld().getName();
        s.x = l.getX();
        s.y = l.getY();
        s.z = l.getZ();
        s.yaw = l.getYaw();
        s.pitch = l.getPitch();
        s.health = p.getHealth();
        s.food = p.getFoodLevel();
        s.saturation = p.getSaturation();
        s.level = p.getLevel();
        s.exp = p.getExp();
        s.gameMode = p.getGameMode();
        s.effects = new ArrayList<>(p.getActivePotionEffects());
        return s;
    }

    Location location() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    /** Teleport first (a world change may swap inventories in other plugins), then put everything back. */
    void restore(Player p) {
        restore(p, null);
    }

    /** Same, but go to "target" (the lobby point) instead of the saved location when it is not null. */
    void restore(Player p, Location target) {
        Location l = target != null ? target : location();
        if (l != null) p.teleport(l);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        PlayerInventory inv = p.getInventory();
        inv.clear();
        inv.setContents(contents);
        for (PotionEffect e : effects) p.addPotionEffect(e);
        p.setFireTicks(0);
        p.setFallDistance(0);
        try {
            p.setHealth(Math.max(1.0, health));
        } catch (IllegalArgumentException ex) {
            p.setHealth(20.0);
        }
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setLevel(level);
        p.setExp(exp);
        p.setGameMode(gameMode);
    }

    // ───────────── recovery.yml (crash safety) ─────────────
    void write(YamlConfiguration y, String path) {
        y.set(path + ".contents", new ArrayList<>(Arrays.asList(contents)));
        y.set(path + ".world", world);
        y.set(path + ".x", x);
        y.set(path + ".y", this.y);
        y.set(path + ".z", z);
        y.set(path + ".yaw", (double) yaw);
        y.set(path + ".pitch", (double) pitch);
        y.set(path + ".health", health);
        y.set(path + ".food", food);
        y.set(path + ".saturation", (double) saturation);
        y.set(path + ".level", level);
        y.set(path + ".exp", (double) exp);
        y.set(path + ".gamemode", gameMode.name());
        y.set(path + ".effects", new ArrayList<>(effects));
    }

    static PlayerState read(YamlConfiguration y, String path) {
        if (!y.isConfigurationSection(path)) return null;
        PlayerState s = new PlayerState();
        List<?> list = y.getList(path + ".contents");
        int n = list == null ? 0 : list.size();
        s.contents = new ItemStack[n];
        for (int i = 0; i < n; i++) {
            Object o = list.get(i);
            if (o instanceof ItemStack it) s.contents[i] = it;
        }
        s.world = y.getString(path + ".world", "world");
        s.x = y.getDouble(path + ".x");
        s.y = y.getDouble(path + ".y");
        s.z = y.getDouble(path + ".z");
        s.yaw = (float) y.getDouble(path + ".yaw");
        s.pitch = (float) y.getDouble(path + ".pitch");
        s.health = y.getDouble(path + ".health", 20.0);
        s.food = y.getInt(path + ".food", 20);
        s.saturation = (float) y.getDouble(path + ".saturation", 5.0);
        s.level = y.getInt(path + ".level");
        s.exp = (float) y.getDouble(path + ".exp");
        try {
            s.gameMode = GameMode.valueOf(y.getString(path + ".gamemode", "SURVIVAL"));
        } catch (IllegalArgumentException e) {
            s.gameMode = GameMode.SURVIVAL;
        }
        List<?> ef = y.getList(path + ".effects");
        if (ef != null) for (Object o : ef) if (o instanceof PotionEffect pe) s.effects.add(pe);
        return s;
    }
}
