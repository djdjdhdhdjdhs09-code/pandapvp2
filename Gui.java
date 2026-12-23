package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** /duel menu, kit selector and Kit Editor. */
final class Gui {
    /** Marks every inventory of this plugin. type = duel, kitselect or kiteditor. */
    static final class GuiHolder implements InventoryHolder {
        final String type;
        final String mode;
        Inventory inv;

        GuiHolder(String type, String mode) {
            this.type = type;
            this.mode = mode;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    static final int SAVE_SLOT = 48;
    static final int RESET_SLOT = 49;
    static final int CANCEL_SLOT = 50;

    private final PandaPvP pl;
    private BukkitTask refresh;

    Gui(PandaPvP pl) {
        this.pl = pl;
    }

    private int modeSlot(String mode) {
        return Math.max(0, Math.min(26, pl.getConfig().getInt("modes." + mode + ".slot", 13)));
    }

    private ItemStack pane(Material m, String name) {
        return pl.cfg.make(m, 1, name, null);
    }

    private void border(Inventory inv) {
        ItemStack dark = pane(Material.BLACK_STAINED_GLASS_PANE, "&8 ");
        ItemStack red = pane(Material.RED_STAINED_GLASS_PANE, "&c ");
        int size = inv.getSize();
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, dark);
            inv.setItem(size - 9 + i, dark);
        }
        for (int i = 9; i < size - 9; i += 9) {
            inv.setItem(i, dark);
            inv.setItem(i + 8, dark);
        }
        inv.setItem(0, red);
        inv.setItem(8, red);
        inv.setItem(size - 9, red);
        inv.setItem(size - 1, red);
    }

    // ───────────── /duel ─────────────
    void openDuel(Player p) {
        if (!pl.game.inWorld(p)) {
            pl.cfg.send(p, "not-in-world");
            return;
        }
        GuiHolder h = new GuiHolder("duel", "");
        Inventory inv = Bukkit.createInventory(h, 27, Cfg.c(pl.getConfig().getString("gui.duel-title", "&8&lPANDA &c&lPVP &8┃ &fDUEL SELECTOR")));
        h.inv = inv;
        fillDuel(inv, p);
        p.openInventory(inv);
        pl.cfg.sound(p, "gui-open");
        startRefresh();
    }

    private void fillDuel(Inventory inv, Player viewer) {
        border(inv);
        int cap = Math.max(1, pl.getConfig().getInt("queue-capacity", 10));
        for (String mode : pl.game.modes()) {
            ConfigurationSection s = pl.getConfig().getConfigurationSection("modes." + mode);
            if (s == null) continue;
            int waiting = pl.game.waiting(mode);
            int playing = pl.game.playing(mode);
            int matches = pl.game.matchCount(mode);
            int total = pl.game.validArenaCount();
            int free = pl.game.freeArenaCount();
            int percent = Math.min(100, waiting * 100 / cap);
            String status = pl.game.queuedIn(viewer.getUniqueId(), mode) ? "SEARCHING"
                    : waiting >= cap ? "FULL" : waiting > 0 ? "WAITING" : "OPEN";
            String avail = total == 0 ? "NO ARENA SET" : free > 0 ? "ARENA READY" : "ALL ARENAS BUSY";
            List<String> lore = new ArrayList<>();
            for (String line : s.getStringList("lore")) {
                lore.add(Cfg.rep(line, "%waiting%", String.valueOf(waiting), "%playing%", String.valueOf(playing),
                        "%status%", status, "%availability%", avail, "%arenas%", free + "/" + total,
                        "%matches%", String.valueOf(matches), "%percent%", String.valueOf(percent),
                        "%capacity%", String.valueOf(cap)));
            }
            Material icon = Cfg.mat(s.getString("icon"), Material.IRON_SWORD);
            inv.setItem(modeSlot(mode), pl.cfg.make(icon, 1, s.getString("display-name", mode), lore));
        }
    }

    /** One task for all open menus, only while somebody looks at one. */
    private void startRefresh() {
        if (refresh != null) return;
        long ticks = Math.max(5L, pl.getConfig().getLong("gui-refresh-ticks", 20L));
        refresh = new BukkitRunnable() {
            @Override
            public void run() {
                boolean any = false;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    InventoryView v = p.getOpenInventory();
                    if (v.getTopInventory().getHolder() instanceof GuiHolder h && h.type.equals("duel")) {
                        any = true;
                        fillDuel(v.getTopInventory(), p);
                    }
                }
                if (!any) {
                    cancel();
                    refresh = null;
                }
            }
        }.runTaskTimer(pl, ticks, ticks);
    }

    void stop() {
        if (refresh != null) refresh.cancel();
        refresh = null;
    }

    void click(Player p, GuiHolder h, int slot) {
        if (h.type.equals("duel")) {
            for (String mode : pl.game.modes()) {
                if (slot == modeSlot(mode)) {
                    pl.cfg.sound(p, "gui-click");
                    pl.game.joinQueue(p, mode);
                    return;
                }
            }
        } else if (h.type.equals("kitselect")) {
            for (String mode : pl.game.modes()) {
                if (slot == modeSlot(mode)) {
                    pl.cfg.sound(p, "gui-click");
                    openEditor(p, mode);
                    return;
                }
            }
        }
    }

    // ───────────── kit selector (book -> choose Spear or Mace) ─────────────
    void openKitSelect(Player p) {
        if (!pl.game.inWorld(p)) {
            pl.cfg.send(p, "not-in-world");
            return;
        }
        if (pl.game.matchOf(p.getUniqueId()) != null) {
            pl.cfg.send(p, "already-in-match");
            return;
        }
        GuiHolder h = new GuiHolder("kitselect", "");
        Inventory inv = Bukkit.createInventory(h, 27, Cfg.c(pl.getConfig().getString("gui.kit-select-title", "&8&lPANDA &c&lPVP &8┃ &fKIT EDITOR")));
        h.inv = inv;
        border(inv);
        for (String mode : pl.game.modes()) {
            ConfigurationSection s = pl.getConfig().getConfigurationSection("modes." + mode);
            if (s == null) continue;
            List<String> lore = new ArrayList<>();
            for (String line : pl.getConfig().getStringList("gui.kit-select-lore")) lore.add(Cfg.rep(line, "%mode%", pl.game.modeName(mode)));
            inv.setItem(modeSlot(mode), pl.cfg.make(Cfg.mat(s.getString("icon"), Material.IRON_SWORD), 1, s.getString("display-name", mode), lore));
        }
        p.openInventory(inv);
        pl.cfg.sound(p, "gui-open");
    }

    // ───────────── Kit Editor ─────────────
    // Top part of the window: gui slots 0-26 = inventory rows, 27-35 = hotbar. Row 5 holds the buttons.
    static int toGui(int kitSlot) {
        return kitSlot < 9 ? 27 + kitSlot : kitSlot - 9;
    }

    static int toKit(int guiSlot) {
        return guiSlot < 27 ? guiSlot + 9 : guiSlot - 27;
    }

    void openEditor(Player p, String mode) {
        if (!pl.game.inWorld(p) || pl.game.matchOf(p.getUniqueId()) != null) return;
        GuiHolder h = new GuiHolder("kiteditor", mode);
        Inventory inv = Bukkit.createInventory(h, 54, Cfg.c(pl.getConfig().getString("gui.kit-editor-title", "&8&lPANDA &c&lPVP &8┃ &fEDIT %mode% KIT").replace("%mode%", pl.game.modeName(mode))));
        h.inv = inv;
        loadGrid(inv, p, mode, false);
        decorateEditor(inv, mode);
        p.openInventory(inv);
        pl.cfg.sound(p, "gui-open");
        pl.cfg.send(p, "kit-editor-hint");
    }

    private void loadGrid(Inventory inv, Player p, String mode, boolean defaults) {
        ItemStack[] grid = defaults ? pl.kits.defaultLayout(mode) : pl.kits.layout(p.getUniqueId(), mode);
        for (int i = 0; i < 36; i++) inv.setItem(toGui(i), grid[i] == null ? null : grid[i].clone());
    }

    private void decorateEditor(Inventory inv, String mode) {
        ItemStack dark = pane(Material.BLACK_STAINED_GLASS_PANE, "&8 ");
        for (int i = 36; i < 54; i++) inv.setItem(i, dark);
        Map<String, ItemStack> d = pl.kits.defaults(mode);
        String[] parts = {"helmet", "chestplate", "leggings", "boots", "offhand"};
        for (int i = 0; i < parts.length; i++) {
            ItemStack it = d.get(parts[i]);
            inv.setItem(38 + i, it == null ? pane(Material.GRAY_STAINED_GLASS_PANE, "&7" + parts[i] + " (fixed)") : it.clone());
        }
        inv.setItem(SAVE_SLOT, button("save"));
        inv.setItem(RESET_SLOT, button("reset"));
        inv.setItem(CANCEL_SLOT, button("cancel"));
    }

    private ItemStack button(String id) {
        ConfigurationSection s = pl.getConfig().getConfigurationSection("gui.buttons." + id);
        if (s == null) return pane(Material.STONE, id);
        return pl.cfg.make(Cfg.mat(s.getString("material"), Material.STONE), 1, s.getString("name"), s.getStringList("lore"));
    }

    void editorClick(Player p, GuiHolder h, int slot) {
        Inventory inv = h.inv;
        if (slot == SAVE_SLOT) {
            ItemStack[] grid = new ItemStack[36];
            for (int g = 0; g < 36; g++) grid[toKit(g)] = inv.getItem(g);
            String err = pl.kits.saveCustom(p.getUniqueId(), h.mode, grid);
            if (err != null) {
                pl.cfg.send(p, err);
                pl.cfg.sound(p, "error");
                return;
            }
            pl.cfg.sound(p, "kit-saved");
            pl.cfg.send(p, "kit-saved", "%mode%", pl.game.modeName(h.mode));
            p.closeInventory();
        } else if (slot == RESET_SLOT) {
            loadGrid(inv, p, h.mode, true);
            pl.cfg.sound(p, "gui-click");
            pl.cfg.send(p, "kit-reset-preview");
        } else if (slot == CANCEL_SLOT) {
            pl.cfg.send(p, "kit-cancelled");
            p.closeInventory();
        }
    }

    static boolean isEditableSlot(int rawSlot) {
        return rawSlot >= 0 && rawSlot < 36;
    }
}
