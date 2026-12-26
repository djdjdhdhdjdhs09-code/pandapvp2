package com.pandamc.pvp;

import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A running duel: exactly two players in exactly one arena. */
final class Match {
    enum Phase { COUNTDOWN, ACTIVE, ENDED }

    final String mode;
    final Arena arena;
    final UUID a;
    final UUID b;
    Phase phase = Phase.COUNTDOWN;
    BukkitTask task;
    Countdown countdown;
    long activeSince;
    final Map<UUID, PlayerState> saved = new HashMap<>();
    final Set<UUID> restored = new HashSet<>();

    Match(String mode, Arena arena, UUID a, UUID b) {
        this.mode = mode;
        this.arena = arena;
        this.a = a;
        this.b = b;
    }

    boolean has(UUID id) {
        return a.equals(id) || b.equals(id);
    }

    UUID other(UUID id) {
        return a.equals(id) ? b : a;
    }
}
