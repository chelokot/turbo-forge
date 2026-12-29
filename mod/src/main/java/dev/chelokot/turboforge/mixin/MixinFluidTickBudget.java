package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.TurboForgeMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.BiConsumer;

@Mixin(ServerLevel.class)
public abstract class MixinFluidTickBudget {

    @Redirect(
        method = "tick",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V",
            ordinal = 1
        )
    )
    private void turboforge$capFluidTickBudget(
        LevelTicks<Fluid> fluidTicks,
        long gameTime,
        int maxTicks,
        BiConsumer<?, ?> ticker
    ) {
        int budget = TurboForgeMod.CONFIG.enableFluidBudget
            ? Math.min(maxTicks, TurboForgeMod.CONFIG.fluidTicksPerTick)
            : maxTicks;
        @SuppressWarnings("unchecked")
        BiConsumer<net.minecraft.core.BlockPos, Fluid> typedTicker =
            (BiConsumer<net.minecraft.core.BlockPos, Fluid>) ticker;
        fluidTicks.tick(gameTime, budget, typedTicker);
    }
}
