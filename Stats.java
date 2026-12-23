package com.pandamc.pvp;

import java.util.UUID;

/** Statistics by UUID, kept in players.yml. */
final class Stats {
    private final Store store;

    Stats(Store store) {
        this.store = store;
    }

    int get(UUID id, String key) {
        return store.y.getInt("players." + id + ".stats." + key);
    }

    void add(UUID id, String name, String key) {
        store.y.set("players." + id + ".name", name);
        store.y.set("players." + id + ".stats." + key, get(id, key) + 1);
    }

    void save() {
        store.save();
    }
}
