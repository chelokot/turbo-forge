package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HopperBlockEntity.class)
public abstract class MixinHopperSleep {

    @Shadow
    private int cooldownTime;

    @Inject(method = "pushItemsTick", at = @At("TAIL"))
    private static void turboforge$sleepIdleHopper(
        Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper, CallbackInfo ci
    ) {
        if (!TurboForgeMod.CONFIG.enableHopperSleep || level.isClientSide()) {
            return;
        }
        MixinHopperSleep acc = (MixinHopperSleep) (Object) hopper;
        if (acc.cooldownTime <= 0) {
            acc.cooldownTime = TurboForgeMod.CONFIG.hopperIdleSleepTicks;
            TurboForgeMod.HOPPER_SLEEPS.incrementAndGet();
        }
    }
}
