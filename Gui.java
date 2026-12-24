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

    private int modeSlot(String mode, int size) {
        return Math.max(0, Math.min(size - 1, pl.getConfig().getInt("modes." + mode + ".slot", 31)));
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

    // ───────────── /duel and /ffa: same menu, different title and lore ─────────────
    void openDuel(Player p) {
        openModes(p, "duel");
    }

    /** type = "duel" (queue for a 1v1) or "ffa" (join Free For All). One button: SPEAR MACE. */
    void openModes(Player p, String type) {
        if (!pl.game.inWorld(p)) {
            pl.cfg.send(p, "not-in-world");
            return;
        }
        GuiHolder h = new GuiHolder(type, "");
        Inventory inv = Bukkit.createInventory(h, 45, Cfg.c(pl.getConfig().getString("gui." + type + "-title", type.equals("ffa") ? "FFA GUI" : "Duel GUI")));
        h.inv = inv;
        fillModes(inv, p, type);
        p.openInventory(inv);
        pl.cfg.sound(p, "gui-open");
        startRefresh();
    }

    private void fillModes(Inventory inv, Player viewer, String type) {
        int cap = Math.max(1, pl.getConfig().getInt("queue-capacity", 10));
        boolean ffa = type.equals("ffa");
        for (String mode : pl.game.modes()) {
            ConfigurationSection s = pl.getConfig().getConfigurationSection("modes." + mode);
            if (s == null) continue;
            int waiting = pl.game.waiting(mode);
            int playing = pl.game.playing(mode);
            int total = pl.game.validArenaCount();
            int free = pl.game.freeArenaCount();
            List<String> lore = new ArrayList<>();
            for (String line : pl.getConfig().getStringList("gui." + type + "-lore")) {
                lore.add(Cfg.rep(line, "%queue%", String.valueOf(waiting), "%waiting%", String.valueOf(waiting),
                        "%fighting%", String.valueOf(playing), "%playing%", String.valueOf(playing),
                        "%players%", String.valueOf(pl.ffa.count()), "%arenas%", free + "/" + total,
                        "%percent%", String.valueOf(Math.min(100, waiting * 100 / cap))));
            }
            Material icon = Cfg.mat(s.getString("icon"), Material.IRON_SWORD);
            String name = ffa ? s.getString("ffa-display-name", s.getString("display-name", mode)) : s.getString("display-name", mode);
            inv.setItem(modeSlot(mode, inv.getSize()), pl.cfg.make(icon, 1, name, lore));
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
                    if (v.getTopInventory().getHolder() instanceof GuiHolder h && (h.type.equals("duel") || h.type.equals("ffa"))) {
                        any = true;
                        fillModes(v.getTopInventory(), p, h.type);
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
        for (String mode : pl.game.modes()) {
            if (slot != modeSlot(mode, h.inv.getSize())) continue;
            pl.cfg.sound(p, "gui-click");
            switch (h.type) {
                case "duel" -> {
                    p.closeInventory();
                    pl.game.joinQueue(p, mode);
                }
                case "ffa" -> {
                    p.closeInventory();
                    pl.ffa.join(p);
                }
                case "kitselect" -> openEditor(p, mode);
                default -> {
                }
            }
            return;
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
        List<String> all = pl.game.modes();
        if (all.size() == 1) {            // only one game mode: open its editor directly
            openEditor(p, all.get(0));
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
            inv.setItem(modeSlot(mode, 27), pl.cfg.make(Cfg.mat(s.getString("icon"), Material.IRON_SWORD), 1, s.getString("display-name", mode), lore));
        }
        p.openInventory(inv);
        pl.cfg.sound(p, "gui-open");
    }

    // ───────────── Kit Editor ─────────────
    // gui 0-26 = inventory rows (kit 9-35), gui 27-35 = hotbar (kit 0-8),
    // gui 38-41 = helmet, chestplate, leggings, boots (kit 39-36), gui 42 = offhand (kit 40).
    static int toGui(int k) {
        if (k < 9) return 27 + k;
        if (k < 36) return k - 9;
        return switch (k) {
            case 39 -> 38;
            case 38 -> 39;
            case 37 -> 40;
            case 36 -> 41;
            case 40 -> 42;
            default -> -1;
        };
    }

    static int toKit(int g) {
        if (g < 27) return g + 9;
        if (g < 36) return g - 27;
        return switch (g) {
            case 38 -> 39;
            case 39 -> 38;
            case 40 -> 37;
            case 41 -> 36;
            case 42 -> 40;
            default -> -1;
        };
    }

    void openEditor(Player p, String mode) {
        if (!pl.game.inWorld(p) || pl.game.matchOf(p.getUniqueId()) != null || pl.ffa.has(p.getUniqueId())) return;
        GuiHolder h = new GuiHolder("kiteditor", mode);
        Inventory inv = Bukkit.createInventory(h, 54, Cfg.c(pl.getConfig().getString("gui.kit-editor-title", "&8&lKit Editor").replace("%mode%", pl.game.modeName(mode))));
        h.inv = inv;
        decorateEditor(inv);
        loadGrid(inv, p, mode, false);
        p.openInventory(inv);
        pl.cfg.sound(p, "gui-open");
        pl.cfg.send(p, "kit-editor-hint");
    }

    private void loadGrid(Inventory inv, Player p, String mode, boolean defaults) {
        ItemStack[] grid = defaults ? pl.kits.defaultLayout(mode) : pl.kits.layout(p.getUniqueId(), mode);
        for (int i = 0; i < Kits.SIZE; i++) {
            int g = toGui(i);
            if (g >= 0) inv.setItem(g, grid[i] == null ? null : grid[i].clone());
        }
    }

    private void decorateEditor(Inventory inv) {
        ItemStack dark = pane(Material.BLACK_STAINED_GLASS_PANE, "&8 ");
        for (int i = 36; i < 54; i++) {
            if (i >= 38 && i <= 42) continue;   // armor + offhand slots stay empty/editable
            inv.setItem(i, dark);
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
            ItemStack[] grid = new ItemStack[Kits.SIZE];
            for (int g = 0; g < 54; g++) {
                if (!isEditableSlot(g)) continue;
                grid[toKit(g)] = inv.getItem(g);
            }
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
        return (rawSlot >= 0 && rawSlot < 36) || (rawSlot >= 38 && rawSlot <= 42);
    }
}
