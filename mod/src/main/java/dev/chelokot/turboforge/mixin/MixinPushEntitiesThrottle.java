package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class MixinPushEntitiesThrottle {

    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void turboforge$throttleDistantPushEntities(CallbackInfo ci) {
        if (!TurboForgeMod.CONFIG.enableAdaptiveAi) {
            return;
        }
        LivingEntity self = (LivingEntity) (Object) this;
        if (self instanceof Player || !(self.level() instanceof ServerLevel level)) {
            return;
        }
        double d2 = PlayerPositionCache.minDistSqToPlayer(level, self.getX(), self.getY(), self.getZ());
        if (d2 > 16.0 * 16.0 && (((self.tickCount + self.getId()) & 1) != 0)) {
            TurboForgeMod.PUSH_CHECKS_SAVED.incrementAndGet();
            ci.cancel();
        }
    }
}
