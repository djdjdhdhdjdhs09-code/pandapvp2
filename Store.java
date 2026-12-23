package com.pandamc.pvp;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;

/** One yml data file (players.yml, arenas.yml, recovery.yml). */
final class Store {
    final YamlConfiguration y;
    private final File file;
    private final PandaPvP pl;

    Store(PandaPvP pl, String name) {
        this.pl = pl;
        this.file = new File(pl.getDataFolder(), name);
        if (!file.exists()) {
            try {
                if (pl.getResource(name) != null) {
                    pl.saveResource(name, false);
                } else {
                    file.getParentFile().mkdirs();
                    file.createNewFile();
                }
            } catch (IOException e) {
                pl.getLogger().warning("Could not create " + name + ": " + e.getMessage());
            }
        }
        this.y = YamlConfiguration.loadConfiguration(file);
    }

    void save() {
        try {
            y.save(file);
        } catch (IOException e) {
            pl.getLogger().warning("Could not save " + file.getName() + ": " + e.getMessage());
        }
    }
}
