package com.pandamc.pvp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** config.yml + messages.yml helpers: colored text, messages, titles, sounds, item builder. */
final class Cfg {
    private static final LegacyComponentSerializer LEG = LegacyComponentSerializer.legacyAmpersand();
    private final PandaPvP pl;
    private YamlConfiguration messages;

    Cfg(PandaPvP pl) {
        this.pl = pl;
        reload();
    }

    void reload() {
        pl.saveDefaultConfig();
        pl.reloadConfig();
        File f = new File(pl.getDataFolder(), "messages.yml");
        if (!f.exists()) pl.saveResource("messages.yml", false);
        messages = YamlConfiguration.loadConfiguration(f);
        InputStream in = pl.getResource("messages.yml");
        if (in != null) {
            messages.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
        }
    }

    // ───────────── text ─────────────
    static Component c(String s) {
        return LEG.deserialize(s == null ? "" : s).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    static String rep(String s, String... kv) {
        for (int i = 0; i + 1 < kv.length; i += 2) s = s.replace(kv[i], kv[i + 1]);
        return s;
    }

    List<String> lines(String key) {
        if (messages.isList(key)) return messages.getStringList(key);
        String s = messages.getString(key);
        List<String> l = new ArrayList<>();
        l.add(s == null ? "&cMissing message: " + key : s);
        return l;
    }

    void send(CommandSender to, String key, String... kv) {
        for (String line : lines(key)) to.sendMessage(c(rep(line, kv)));
    }

    String first(String key, String... kv) {
        List<String> l = lines(key);
        return rep(l.isEmpty() ? "" : l.get(0), kv);
    }

    void title(Player p, String title, String sub) {
        p.showTitle(Title.title(c(title), c(sub),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(900), Duration.ofMillis(100))));
    }

    void sound(Player p, String key) {
        String s = pl.getConfig().getString("sounds." + key, "");
        if (s == null || s.isEmpty()) return;
        p.playSound(p.getLocation(), s, 1f, 1f);
    }

    // ───────────── items ─────────────
    /** "NETHERITE_SPEAR|DIAMOND_SWORD" = the first material that exists on this server. */
    static Material mat(String spec, Material def) {
        if (spec == null) return def;
        for (String part : spec.split("\\|")) {
            Material m = Material.matchMaterial(part.trim().toUpperCase());
            if (m != null && m.isItem()) return m;
        }
        return def;
    }

    ItemStack make(Material m, int amount, String name, List<String> lore) {
        ItemStack it = new ItemStack(m, Math.max(1, amount));
        ItemMeta meta = it.getItemMeta();
        if (name != null) meta.displayName(c(name));
        if (lore != null) {
            List<Component> l = new ArrayList<>();
            for (String s : lore) l.add(c(s));
            meta.lore(l);
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        it.setItemMeta(meta);
        return it;
    }
}
