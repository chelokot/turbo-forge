package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class MixinChunkTickThrottle {

    @Inject(method = "tickChunk", at = @At("HEAD"), cancellable = true)
    private void turboforge$throttleDistantChunkTick(LevelChunk chunk, int randomTickSpeed, CallbackInfo ci) {
        if (!TurboForgeMod.CONFIG.enableAdaptiveAi) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        ChunkPos pos = chunk.getPos();
        double cx = (pos.x << 4) + 8.0;
        double cz = (pos.z << 4) + 8.0;
        double d2 = PlayerPositionCache.minHorizDistSqToPlayer(self, cx, cz);
        if (d2 > 72.0 * 72.0) {
            long phase = self.getGameTime() + pos.x * 19L + pos.z * 11L;
            if ((phase & 1L) != 0L) {
                TurboForgeMod.CHUNK_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
        }
    }
}
