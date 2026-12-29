package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Level.class)
public abstract class MixinBlockEntityThrottle {

    @Redirect(
        method = "tickBlockEntities",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/TickingBlockEntity;tick()V")
    )
    private void turboforge$throttleDistantBlockEntity(TickingBlockEntity ticker) {
        Level self = (Level) (Object) this;
        if (TurboForgeMod.CONFIG.enableAdaptiveAi && self instanceof ServerLevel sl) {
            BlockPos pos = ticker.getPos();
            if (pos != null) {
                double d2 = PlayerPositionCache.minHorizDistSqToPlayer(sl, pos.getX() + 0.5, pos.getZ() + 0.5);
                if (d2 > 56.0 * 56.0) {
                    long phase = sl.getGameTime() + (pos.getX() * 13L) + (pos.getZ() * 7L);
                    if ((phase & 3L) != 0L) {
                        TurboForgeMod.BE_TICKS_SAVED.incrementAndGet();
                        return;
                    }
                }
            }
        }
        ticker.tick();
    }
}
