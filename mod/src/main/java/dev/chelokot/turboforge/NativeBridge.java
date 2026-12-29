package dev.chelokot.turboforge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class NativeBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("TurboForge/Native");
    private static volatile boolean loaded = false;

    static {
        tryLoad();
    }

    private NativeBridge() {}

    private static void tryLoad() {
        String os = System.getProperty("os.name", "").toLowerCase();
        String arch = System.getProperty("os.arch", "").toLowerCase();
        String resource;
        String suffix;
        if (os.contains("linux") && (arch.contains("64") || arch.contains("amd64") || arch.contains("x86_64"))) {
            resource = "/natives/linux-x86_64/libturbo_forge_native.so";
            suffix = ".so";
        } else if (os.contains("win") && arch.contains("64")) {
            resource = "/natives/windows-x86_64/turbo_forge_native.dll";
            suffix = ".dll";
        } else {
            LOGGER.warn("No bundled native library for {}/{}; falling back to pure Java fast-paths", os, arch);
            return;
        }

        try (InputStream in = NativeBridge.class.getResourceAsStream(resource)) {
            if (in == null) {
                LOGGER.warn("Native resource {} not found in JAR; falling back to pure Java fast-paths", resource);
                return;
            }
            Path tmp = Files.createTempFile("turbo_forge_native_", suffix);
            tmp.toFile().deleteOnExit();
            Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            System.load(tmp.toAbsolutePath().toString());
            int ver = nativeVersion();
            loaded = (ver >= 1);
            LOGGER.info("Loaded TurboForge Rust native engine v{} ({})", ver, resource);
        } catch (Throwable t) {
            LOGGER.warn("Failed loading TurboForge native library: {}; using pure Java fast-paths", t.toString());
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static native int nativeVersion();

    public static native boolean spatialRebuild(int dimId, int[] ids, int[] flags, double[] bounds);

    public static native int spatialQueryAabb(
        int dimId,
        double qx0, double qy0, double qz0,
        double qx1, double qy1, double qz1,
        int requiredMask,
        int excludeId,
        int[] outIds
    );

    public static native int chunkPut(long key, byte[] data);

    public static native byte[] chunkGet(long key);

    public static native boolean chunkRemove(long key);

    public static native int astarSolve(
        byte[] grid,
        int sx, int sy, int sz,
        int startX, int startY, int startZ,
        int goalX, int goalY, int goalZ,
        int maxExpansions,
        int[] outXyz
    );

    public static native long[] telemetry();
}
