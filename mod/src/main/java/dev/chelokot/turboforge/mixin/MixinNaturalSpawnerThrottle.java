package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NaturalSpawner.class)
public abstract class MixinNaturalSpawnerThrottle {

    @Inject(method = "spawnForChunk", at = @At("HEAD"), cancellable = true)
    private static void turboforge$throttleNaturalSpawner(
        ServerLevel level,
        LevelChunk chunk,
        NaturalSpawner.SpawnState spawnState,
        boolean spawnFriendlies,
        boolean spawnMonsters,
        boolean forcedDespawn,
        CallbackInfo ci
    ) {
        if (!TurboForgeMod.CONFIG.enableNaturalSpawnerOpt) {
            return;
        }
        int stride = TurboForgeMod.CONFIG.spawnerInterval;
        ChunkPos pos = chunk.getPos();
        if (stride > 1) {
            long phase = level.getGameTime() + (pos.x * 31L) + (pos.z * 17L);
            if ((phase % stride) != 0) {
                TurboForgeMod.SPAWN_CHECKS_SAVED.incrementAndGet();
                ci.cancel();
                return;
            }
        }
        double cx = (pos.x << 4) + 8.0;
        double cz = (pos.z << 4) + 8.0;
        double d2 = PlayerPositionCache.minHorizDistSqToPlayer(level, cx, cz);
        if (d2 > TurboForgeMod.CONFIG.spawnerMaxDistSq) {
            TurboForgeMod.SPAWN_CHECKS_SAVED.incrementAndGet();
            ci.cancel();
        }
    }
}
