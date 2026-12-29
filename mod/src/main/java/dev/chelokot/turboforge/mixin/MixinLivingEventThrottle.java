package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ForgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LivingEntity.class)
public abstract class MixinLivingEventThrottle {

    @Redirect(
        method = "tick",
        at = @At(value = "INVOKE", target = "Lnet/minecraftforge/common/ForgeHooks;onLivingTick(Lnet/minecraft/world/entity/LivingEntity;)Z", remap = false)
    )
    private boolean turboforge$throttleDistantLivingTickEvent(LivingEntity entity) {
        if (!TurboForgeMod.CONFIG.enableAdaptiveAi || entity instanceof Player) {
            return ForgeHooks.onLivingTick(entity);
        }
        if (entity.level() instanceof ServerLevel level) {
            boolean isBossOrCombat = entity.hurtTime > 0
                || entity.getMaxHealth() >= 100.0f
                || !entity.canChangeDimensions()
                || (entity instanceof Mob m && m.getTarget() != null);
            if (!isBossOrCombat) {
                double d2 = PlayerPositionCache.minDistSqToPlayer(level, entity.getX(), entity.getY(), entity.getZ());
                if (d2 > 36.0 * 36.0 && (((entity.tickCount + entity.getId()) & 3) != 0)) {
                    TurboForgeMod.LIVING_EVENTS_SAVED.incrementAndGet();
                    return false;
                }
            }
        }
        return ForgeHooks.onLivingTick(entity);
    }
}
