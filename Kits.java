package com.pandamc.pvp;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Default kits (kits.yml) and the personal layouts of players (players.yml). */
final class Kits {
    private final PandaPvP pl;
    private final Store players;
    private YamlConfiguration kitsYml;

    Kits(PandaPvP pl, Store players) {
        this.pl = pl;
        this.players = players;
        reload();
    }

    void reload() {
        File f = new File(pl.getDataFolder(), "kits.yml");
        if (!f.exists()) pl.saveResource("kits.yml", false);
        kitsYml = YamlConfiguration.loadConfiguration(f);
    }

    // ───────────── item text: MATERIAL:AMOUNT:enchant=level,unbreakable ─────────────
    ItemStack parse(String spec) {
        String[] p = spec.trim().split(":", 3);
        org.bukkit.Material m = Cfg.mat(p[0], null);
        if (m == null) {
            pl.getLogger().warning("kits.yml: unknown material '" + p[0] + "' (skipped)");
            return null;
        }
        int amount = 1;
        if (p.length > 1 && !p[1].isBlank()) {
            try {
                amount = Integer.parseInt(p[1].trim());
            } catch (NumberFormatException ignored) {
                // keep 1
            }
        }
        ItemStack it = new ItemStack(m, Math.max(1, Math.min(amount, m.getMaxStackSize())));
        if (p.length > 2) {
            ItemMeta meta = it.getItemMeta();
            for (String tok : p[2].split(",")) {
                tok = tok.trim();
                if (tok.isEmpty()) continue;
                if (tok.equalsIgnoreCase("unbreakable")) {
                    meta.setUnbreakable(true);
                    continue;
                }
                String[] kv = tok.split("=");
                Enchantment en = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(kv[0].trim().toLowerCase()));
                if (en == null) {
                    pl.getLogger().warning("kits.yml: unknown enchantment '" + kv[0] + "' (skipped)");
                    continue;
                }
                int lvl = 1;
                if (kv.length > 1) {
                    try {
                        lvl = Integer.parseInt(kv[1].trim());
                    } catch (NumberFormatException ignored) {
                        // keep 1
                    }
                }
                meta.addEnchant(en, lvl, true);
            }
            it.setItemMeta(meta);
        }
        return it;
    }

    /** slot name (helmet, chestplate, leggings, boots, offhand, or 0-35) -> item. */
    Map<String, ItemStack> defaults(String mode) {
        Map<String, ItemStack> out = new LinkedHashMap<>();
        ConfigurationSection s = kitsYml.getConfigurationSection("kits." + mode + ".slots");
        if (s == null) return out;
        for (String key : s.getKeys(false)) {
            String spec = s.getString(key);
            if (spec == null) continue;
            ItemStack it = parse(spec);
            if (it != null) out.put(key.toLowerCase(), it);
        }
        return out;
    }

    ItemStack[] defaultLayout(String mode) {
        ItemStack[] grid = new ItemStack[36];
        for (Map.Entry<String, ItemStack> e : defaults(mode).entrySet()) {
            try {
                int slot = Integer.parseInt(e.getKey());
                if (slot >= 0 && slot < 36) grid[slot] = e.getValue();
            } catch (NumberFormatException ignored) {
                // armor / offhand
            }
        }
        return grid;
    }

    boolean hasCustom(UUID id, String mode) {
        return players.y.isConfigurationSection("players." + id + ".kits." + mode);
    }

    /** The saved layout of the player, or the default one. */
    ItemStack[] layout(UUID id, String mode) {
        ConfigurationSection s = players.y.getConfigurationSection("players." + id + ".kits." + mode);
        if (s == null) return defaultLayout(mode);
        ItemStack[] grid = new ItemStack[36];
        for (String key : s.getKeys(false)) {
            try {
                int slot = Integer.parseInt(key);
                ItemStack it = s.getItemStack(key);
                if (slot >= 0 && slot < 36 && it != null) grid[slot] = it;
            } catch (NumberFormatException ignored) {
                // ignore
            }
        }
        // a broken save never leaves a player without a kit
        return check(mode, grid) == null ? grid : defaultLayout(mode);
    }

    private static int find(List<ItemStack> protos, ItemStack it) {
        for (int i = 0; i < protos.size(); i++) if (protos.get(i).isSimilar(it)) return i;
        return -1;
    }

    private static ItemStack one(ItemStack it) {
        ItemStack c = it.clone();
        c.setAmount(1);
        return c;
    }

    /** null = valid. The grid must contain exactly the items (and amounts) of the default kit, only moved around. */
    String check(String mode, ItemStack[] grid) {
        List<ItemStack> protos = new ArrayList<>();
        List<Integer> need = new ArrayList<>();
        for (ItemStack d : defaultLayout(mode)) {
            if (d == null) continue;
            int i = find(protos, d);
            if (i < 0) {
                protos.add(one(d));
                need.add(d.getAmount());
            } else {
                need.set(i, need.get(i) + d.getAmount());
            }
        }
        int[] have = new int[protos.size()];
        for (ItemStack g : grid) {
            if (g == null || g.getType().isAir()) continue;
            int i = find(protos, g);
            if (i < 0) return "kit-invalid";
            have[i] += g.getAmount();
        }
        for (int i = 0; i < have.length; i++) if (have[i] != need.get(i)) return "kit-missing";
        return null;
    }

    /** Returns a message key on failure, null when saved. */
    String saveCustom(UUID id, String mode, ItemStack[] grid) {
        String err = check(mode, grid);
        if (err != null) return err;
        String base = "players." + id + ".kits." + mode;
        players.y.set(base, null);
        for (int i = 0; i < 36 && i < grid.length; i++) {
            if (grid[i] != null && !grid[i].getType().isAir()) players.y.set(base + "." + i, grid[i]);
        }
        players.save();
        return null;
    }

    void resetCustom(UUID id, String mode) {
        players.y.set("players." + id + ".kits." + mode, null);
        players.save();
    }

    /** Clear the player and give the kit: default armor + the saved (or default) layout. */
    void apply(Player p, String mode) {
        PlayerInventory inv = p.getInventory();
        inv.clear();
        Map<String, ItemStack> d = defaults(mode);
        inv.setHelmet(d.get("helmet"));
        inv.setChestplate(d.get("chestplate"));
        inv.setLeggings(d.get("leggings"));
        inv.setBoots(d.get("boots"));
        ItemStack off = d.get("offhand");
        if (off != null) inv.setItemInOffHand(off);
        ItemStack[] grid = layout(p.getUniqueId(), mode);
        for (int i = 0; i < 36; i++) if (grid[i] != null) inv.setItem(i, grid[i].clone());
    }
}
