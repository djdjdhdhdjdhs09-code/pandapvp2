package com.pandamc.pvp;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** One arena = exactly two spawn points and at most one running match. */
final class Arena {
    record Pos(String world, double x, double y, double z, float yaw, float pitch) {
        Location toLoc() {
            World w = Bukkit.getWorld(world);
            return w == null ? null : new Location(w, x, y, z, yaw, pitch);
        }

        static Pos of(Location l) {
            return new Pos(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
        }
    }

    final String id;
    Pos p1;
    Pos p2;
    Match current;

    Arena(String id) {
        this.id = id;
    }

    /** Both spawns saved and their worlds loaded. */
    boolean valid() {
        return p1 != null && p2 != null && p1.toLoc() != null && p2.toLoc() != null;
    }

    boolean busy() {
        return current != null;
    }

    Location spawn(int n) {
        return n == 1 ? (p1 == null ? null : p1.toLoc()) : (p2 == null ? null : p2.toLoc());
    }

    /** Middle point between the two spawns. */
    Location center() {
        Location a = spawn(1);
        Location b = spawn(2);
        if (a == null || b == null || a.getWorld() != b.getWorld()) return a;
        return new Location(a.getWorld(), (a.getX() + b.getX()) / 2, (a.getY() + b.getY()) / 2, (a.getZ() + b.getZ()) / 2);
    }
}
