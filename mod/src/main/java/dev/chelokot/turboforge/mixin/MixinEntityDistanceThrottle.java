package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.WaterAnimal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class MixinEntityDistanceThrottle {

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void turboforge$adaptiveEntityTick(Entity entity, CallbackInfo ci) {
        if (!TurboForgeMod.CONFIG.enableAdaptiveAi || !(entity instanceof Mob mob)) {
            return;
        }
        if (mob.hurtTime > 0
            || mob.getTarget() != null
            || !mob.canChangeDimensions()
            || mob.getMaxHealth() >= 100.0f
            || mob.isVehicle()
            || mob.isPassenger()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        double d2 = PlayerPositionCache.minDistSqToPlayer(self, mob.getX(), mob.getY(), mob.getZ());

        if (mob instanceof WaterAnimal || mob instanceof AmbientCreature) {
            if (d2 > 16.0 * 16.0 && (((mob.tickCount + mob.getId()) & 3) != 0)) {
                mob.tickCount++;
                TurboForgeMod.ENTITY_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
            return;
        }

        if (d2 <= TurboForgeMod.CONFIG.entityFullRateDistSq) {
            return;
        }
        int phase = mob.tickCount + mob.getId();
        if (d2 <= TurboForgeMod.CONFIG.entityHalfRateDistSq) {
            if ((phase & 1) != 0) {
                mob.tickCount++;
                TurboForgeMod.ENTITY_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
        } else if (d2 <= TurboForgeMod.CONFIG.entityQuarterRateDistSq) {
            if ((phase & 3) != 0) {
                mob.tickCount++;
                TurboForgeMod.ENTITY_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
        } else {
            if ((phase & 7) != 0) {
                mob.tickCount++;
                TurboForgeMod.ENTITY_TICKS_SAVED.incrementAndGet();
                ci.cancel();
            }
        }
    }
}
