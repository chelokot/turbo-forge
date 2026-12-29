package dev.chelokot.turboforge.mixin;

import dev.chelokot.turboforge.NativeBridge;
import dev.chelokot.turboforge.TurboForgeMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.nio.file.Path;

@Mixin(RegionFileStorage.class)
public abstract class MixinRustChunkCache {

    @Shadow
    @Final
    private Path folder;

    @Unique
    private long turboforge$cacheKey(ChunkPos pos) {
        long h = (long) folder.hashCode() * 0x9E3779B97F4A7C15L;
        return h ^ pos.toLong();
    }

    @Inject(method = "read", at = @At("HEAD"), cancellable = true)
    private void turboforge$tryRustCacheRead(ChunkPos pos, CallbackInfoReturnable<CompoundTag> cir) {
        if (!TurboForgeMod.CONFIG.enableRustChunkCache || !NativeBridge.isLoaded()) {
            return;
        }
        byte[] raw = NativeBridge.chunkGet(turboforge$cacheKey(pos));
        if (raw == null || raw.length == 0) {
            return;
        }
        try (DataInputStream dis = new DataInputStream(new ByteArrayInputStream(raw))) {
            CompoundTag tag = NbtIo.read(dis);
            TurboForgeMod.RUST_CHUNK_HITS.incrementAndGet();
            cir.setReturnValue(tag);
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "write", at = @At("HEAD"))
    private void turboforge$populateRustCacheWrite(ChunkPos pos, CompoundTag tag, CallbackInfo ci) {
        if (!TurboForgeMod.CONFIG.enableRustChunkCache || !NativeBridge.isLoaded()) {
            return;
        }
        long key = turboforge$cacheKey(pos);
        if (tag == null) {
            NativeBridge.chunkRemove(key);
            return;
        }
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
            try (DataOutputStream dos = new DataOutputStream(baos)) {
                NbtIo.write(tag, dos);
            }
            NativeBridge.chunkPut(key, baos.toByteArray());
        } catch (Throwable ignored) {
        }
    }
}
