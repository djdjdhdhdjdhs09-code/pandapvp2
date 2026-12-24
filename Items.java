package com.pandamc.pvp;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** The protected lobby items: DUEL SELECTOR (diamond), KIT EDITOR (book), LEAVE QUEUE (barrier). */
final class Items {
    private final PandaPvP pl;
    private final NamespacedKey key;

    Items(PandaPvP pl) {
        this.pl = pl;
        this.key = new NamespacedKey(pl, "lobby_item");
    }

    ItemStack build(String id) {
        ConfigurationSection s = pl.getConfig().getConfigurationSection("lobby-items." + id);
        if (s == null) return new ItemStack(Material.STONE);
        ItemStack it = pl.cfg.make(Cfg.mat(s.getString("material"), Material.STONE), 1, s.getString("name"), s.getStringList("lore"));
        ItemMeta meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        it.setItemMeta(meta);
        return it;
    }

    int slot(String id) {
        return Math.max(0, Math.min(8, pl.getConfig().getInt("lobby-items." + id + ".slot", id.equals("kit") ? 8 : 0)));
    }

    /** "duel", "ffa", "kit", "leave" or null. */
    String tag(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    void removeLobby(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            if (tag(inv.getItem(i)) != null) inv.setItem(i, null);
        }
        if (tag(p.getItemOnCursor()) != null) p.setItemOnCursor(null);
    }

    void giveLobby(Player p) {
        removeLobby(p);
        PlayerInventory inv = p.getInventory();
        inv.setItem(slot("duel"), build("duel"));
        inv.setItem(slot("ffa"), build("ffa"));
        inv.setItem(slot("kit"), build("kit"));
    }

    /** While searching the LEAVE QUEUE item (slot 8) replaces the book. */
    void giveQueue(Player p) {
        removeLobby(p);
        PlayerInventory inv = p.getInventory();
        inv.setItem(slot("duel"), build("duel"));
        inv.setItem(slot("leave"), build("leave"));
    }

    /** Put back what is missing (never touches other items). */
    void ensure(Player p, boolean queued) {
        PlayerInventory inv = p.getInventory();
        String second = queued ? "leave" : "kit";
        boolean ok = "duel".equals(tag(inv.getItem(slot("duel")))) && second.equals(tag(inv.getItem(slot(second))));
        if (ok) return;
        if (queued) giveQueue(p);
        else giveLobby(p);
    }
}
