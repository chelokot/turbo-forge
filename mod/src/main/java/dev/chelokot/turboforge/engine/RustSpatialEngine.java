package dev.chelokot.turboforge.engine;

import dev.chelokot.turboforge.NativeBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class RustSpatialEngine {
    public static final int FLAG_LIVING = 1;
    public static final int FLAG_MONSTER = 1 << 1;
    public static final int FLAG_PLAYER = 1 << 2;

    private static final AtomicInteger NEXT_DIM_ID = new AtomicInteger(1);
    private static final Map<ServerLevel, Integer> DIM_IDS = new ConcurrentHashMap<>();

    private int[] idBuf = new int[512];
    private int[] flagBuf = new int[512];
    private double[] boundBuf = new double[512 * 6];

    public int dimId(ServerLevel level) {
        return DIM_IDS.computeIfAbsent(level, k -> NEXT_DIM_ID.getAndIncrement());
    }

    public void syncDimension(ServerLevel level) {
        if (!NativeBridge.isLoaded()) {
            return;
        }
        int count = 0;
        for (Entity e : level.getAllEntities()) {
            if (e.isRemoved()) continue;
            if (count >= idBuf.length) {
                int newCap = idBuf.length * 2;
                idBuf = java.util.Arrays.copyOf(idBuf, newCap);
                flagBuf = java.util.Arrays.copyOf(flagBuf, newCap);
                boundBuf = java.util.Arrays.copyOf(boundBuf, newCap * 6);
            }
            idBuf[count] = e.getId();
            int fl = 0;
            if (e instanceof LivingEntity) fl |= FLAG_LIVING;
            if (e instanceof Monster) fl |= FLAG_MONSTER;
            if (e instanceof Player) fl |= FLAG_PLAYER;
            flagBuf[count] = fl;
            AABB bb = e.getBoundingBox();
            int b = count * 6;
            boundBuf[b] = bb.minX;
            boundBuf[b + 1] = bb.minY;
            boundBuf[b + 2] = bb.minZ;
            boundBuf[b + 3] = bb.maxX;
            boundBuf[b + 4] = bb.maxY;
            boundBuf[b + 5] = bb.maxZ;
            count++;
        }
        int[] ids = java.util.Arrays.copyOf(idBuf, count);
        int[] fls = java.util.Arrays.copyOf(flagBuf, count);
        double[] bds = java.util.Arrays.copyOf(boundBuf, count * 6);
        NativeBridge.spatialRebuild(dimId(level), ids, fls, bds);
    }

    public int queryAabb(ServerLevel level, AABB box, int requiredMask, int excludeId, int[] outIds) {
        if (!NativeBridge.isLoaded()) {
            return -1;
        }
        return NativeBridge.spatialQueryAabb(
            dimId(level),
            box.minX, box.minY, box.minZ,
            box.maxX, box.maxY, box.maxZ,
            requiredMask, excludeId, outIds
        );
    }
}
