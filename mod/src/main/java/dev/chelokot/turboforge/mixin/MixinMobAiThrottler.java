package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

@Mixin(Mob.class)
public abstract class MixinMobAiThrottler {

    @Shadow
    @Nullable
    public abstract LivingEntity getTarget();

    @Inject(method = "serverAiStep", at = @At("HEAD"), cancellable = true)
    private void turboforge$adaptiveAiStep(CallbackInfo ci) {
        if (!TurboForgeMod.CONFIG.enableAdaptiveAi) {
            return;
        }
        Mob self = (Mob) (Object) this;
        if (!(self.level() instanceof ServerLevel level)) {
            return;
        }
        if (self.hurtTime > 0 || !self.canChangeDimensions() || self.getMaxHealth() >= 100.0f) {
            return;
        }
        double distSq = PlayerPositionCache.minDistSqToPlayer(level, self.getX(), self.getY(), self.getZ());
        if (self.getTarget() != null) {
            if (distSq <= 24.0 * 24.0) {
                return;
            }
            if (((self.tickCount + self.getId()) & 1) != 0) {
                TurboForgeMod.AI_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
            return;
        }
        if (distSq <= TurboForgeMod.CONFIG.aiFullRateDistSq) {
            return;
        }
        int tickPhase = (self.tickCount + self.getId());
        if (distSq <= TurboForgeMod.CONFIG.aiHalfRateDistSq) {
            if ((tickPhase & 1) != 0) {
                TurboForgeMod.AI_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
        } else {
            if ((tickPhase & 3) != 0) {
                TurboForgeMod.AI_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
        }
    }
}
