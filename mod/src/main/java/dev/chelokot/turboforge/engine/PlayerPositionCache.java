package dev.chelokot.turboforge.engine;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerPositionCache {
    private static final class Snapshot {
        double[] x;
        double[] y;
        double[] z;
        int count;
    }

    private static final Map<ServerLevel, Snapshot> CACHE = new ConcurrentHashMap<>();

    private PlayerPositionCache() {}

    public static void update(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        int n = players.size();
        Snapshot snap = CACHE.computeIfAbsent(level, k -> new Snapshot());
        if (snap.x == null || snap.x.length < n) {
            int cap = Math.max(8, n);
            snap.x = new double[cap];
            snap.y = new double[cap];
            snap.z = new double[cap];
        }
        for (int i = 0; i < n; i++) {
            ServerPlayer p = players.get(i);
            snap.x[i] = p.getX();
            snap.y[i] = p.getY();
            snap.z[i] = p.getZ();
        }
        snap.count = n;
    }

    public static double minDistSqToPlayer(ServerLevel level, double ex, double ey, double ez) {
        Snapshot snap = CACHE.get(level);
        if (snap == null || snap.count == 0) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        double[] xs = snap.x;
        double[] ys = snap.y;
        double[] zs = snap.z;
        int n = snap.count;
        for (int i = 0; i < n; i++) {
            double dx = ex - xs[i];
            double dy = ey - ys[i];
            double dz = ez - zs[i];
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 < best) {
                best = d2;
            }
        }
        return best;
    }

    public static double minHorizDistSqToPlayer(ServerLevel level, double ex, double ez) {
        Snapshot snap = CACHE.get(level);
        if (snap == null || snap.count == 0) {
            return Double.MAX_VALUE;
        }
        double best = Double.MAX_VALUE;
        double[] xs = snap.x;
        double[] zs = snap.z;
        int n = snap.count;
        for (int i = 0; i < n; i++) {
            double dx = ex - xs[i];
            double dz = ez - zs[i];
            double d2 = dx * dx + dz * dz;
            if (d2 < best) {
                best = d2;
            }
        }
        return best;
    }

    public static void clear(ServerLevel level) {
        CACHE.remove(level);
    }
}
