package dev.chelokot.turbobench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.core.Direction;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Mod("turbobench")
public class TurboBenchMod {
    private static final Logger LOGGER = LoggerFactory.getLogger("TurboBench");

    private final boolean enabled = Boolean.parseBoolean(System.getProperty("turbobench.enabled", "false"));
    private final int playerCount = Integer.parseInt(System.getProperty("turbobench.players", "7"));
    private final int warmupTicks = Integer.parseInt(System.getProperty("turbobench.warmupTicks", "400"));
    private final int measureTicks = Integer.parseInt(System.getProperty("turbobench.measureTicks", "1200"));
    private final String outPath = System.getProperty("turbobench.out", "turbobench-result.json");
    private final String profilerBin = System.getProperty("turbobench.asprof", "");
    private final String profilerOut = System.getProperty("turbobench.flamegraph", "");
    private final boolean spawnMobs = Boolean.parseBoolean(System.getProperty("turbobench.spawnMobs", "true"));
    private final boolean buildFactory = Boolean.parseBoolean(System.getProperty("turbobench.buildFactory", "true"));
    private final double speedScale = Double.parseDouble(System.getProperty("turbobench.speedScale", "1.0"));

    private final List<BotSlot> bots = new ArrayList<>();
    private boolean initialized = false;
    private boolean profilerStarted = false;
    private int benchTick = 0;
    private long tickStartNs = 0L;
    private double[] measuredMspt;
    private long measureWallStartNs = 0L;
    private long measureGcCountStart = 0L;
    private long measureGcTimeMsStart = 0L;
    private long measureCpuNsStart = 0L;
    private long maxRssMb = 0L;
    private long sumEntities = 0L;
    private long sumChunks = 0L;
    private int sampleCount = 0;
    private boolean finished = false;

    private static class BotSlot {
        final ServerPlayer player;
        final EmbeddedChannel channel;
        final String role;
        final double centerX;
        final double centerZ;
        final double radius;
        final double angularSpeed;
        final double phase;

        BotSlot(ServerPlayer player, EmbeddedChannel channel, String role,
                double centerX, double centerZ, double radius, double angularSpeed, double phase) {
            this.player = player;
            this.channel = channel;
            this.role = role;
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
            this.angularSpeed = angularSpeed;
            this.phase = phase;
        }
    }

    public TurboBenchMod() {
        if (enabled) {
            MinecraftForge.EVENT_BUS.register(this);
            LOGGER.info("TurboBench armed: players={} warmup={} measure={} out={}",
                playerCount, warmupTicks, measureTicks, outPath);
        }
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (!enabled || initialized) {
            return;
        }
        initialized = true;
        measuredMspt = new double[measureTicks];
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(Level.NETHER);
        ServerLevel end = server.getLevel(Level.END);

        overworld.setDayTime(14000L);

        Object[][] specs = new Object[][] {
            {"ow_explore_1", overworld, 0.0, 0.0, 220.0, 0.008, 0.0},
            {"ow_explore_2", overworld, 900.0, 0.0, 220.0, 0.007, 1.3},
            {"ow_explore_3", overworld, -900.0, 800.0, 220.0, 0.009, 2.5},
            {"ow_combat",    overworld, 0.0, -900.0, 48.0, 0.03, 0.7},
            {"ow_factory",   overworld, 800.0, 800.0, 12.0, 0.02, 0.2},
            {"nether_1",     nether != null ? nether : overworld, 120.0, 120.0, 140.0, 0.008, 0.5},
            {"end_1",        end != null ? end : overworld, 200.0, 200.0, 160.0, 0.008, 1.9},
        };

        int count = Math.min(playerCount, specs.length);
        for (int i = 0; i < count; i++) {
            Object[] s = specs[i];
            String role = (String) s[0];
            ServerLevel targetLevel = (ServerLevel) s[1];
            double cx = (Double) s[2];
            double cz = (Double) s[3];
            double rad = (Double) s[4];
            double spd = (Double) s[5];
            double ph = (Double) s[6];

            ServerPlayer bot = spawnBot(server, targetLevel, "BenchBot" + (i + 1), cx, cz);
            if (bot != null) {
                EmbeddedChannel ch = (EmbeddedChannel) bot.connection.connection.channel();
                bots.add(new BotSlot(bot, ch, role, cx, cz, rad, spd, ph));
                LOGGER.info("Spawned {} ({}) in {} at ({}, {})",
                    bot.getName().getString(), role, targetLevel.dimension().location(), (int) cx, (int) cz);
            }
        }

        if (buildFactory) {
            buildDeterministicFactory(overworld, 800, 800);
        }
        if (spawnMobs) {
            spawnHorrorStressWave(overworld, 0, -900, 55);
            spawnHorrorStressWave(overworld, 0, 0, 20);
            spawnHorrorStressWave(overworld, 900, 0, 20);
            spawnHorrorStressWave(overworld, -900, 800, 20);
        }
    }

    private ServerPlayer spawnBot(MinecraftServer server, ServerLevel level, String name, double x, double z) {
        try {
            UUID uuid = UUID.nameUUIDFromBytes(("TurboBench:" + name).getBytes());
            GameProfile profile = new GameProfile(uuid, name);
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            EmbeddedChannel channel = new EmbeddedChannel(connection);
            connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);

            ServerPlayer player = new ServerPlayer(server, level, profile);
            double y = findSafeYBlocking(level, (int) x, (int) z);
            player.setPos(x, y, z);
            server.getPlayerList().placeNewPlayer(connection, player);
            if (player.level() != level) {
                player.teleportTo(level, x, y, z, 0f, 0f);
            }
            player.setGameMode(GameType.SURVIVAL);
            player.setInvulnerable(true);
            drainChannel(channel);
            return player;
        } catch (Throwable t) {
            LOGGER.error("Failed spawning bot {}: {}", name, t.toString(), t);
            return null;
        }
    }

    private double findSafeY(ServerLevel level, int x, int z) {
        if (level.dimension() == Level.NETHER) {
            return 72.0;
        }
        if (level.dimension() == Level.END) {
            return 80.0;
        }
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk != null) {
            int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
            return Math.max(66, top + 2);
        }
        return 100.0;
    }

    private double findSafeYBlocking(ServerLevel level, int x, int z) {
        if (level.dimension() == Level.NETHER) {
            return 72.0;
        }
        if (level.dimension() == Level.END) {
            return 80.0;
        }
        level.getChunk(x >> 4, z >> 4);
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return Math.max(66, top + 2);
    }

    private void buildDeterministicFactory(ServerLevel level, int cx, int cz) {
        int baseY = (int) findSafeYBlocking(level, cx, cz) - 1;
        BlockState hopperEast = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST);
        BlockState hopperWest = Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST);
        int placed = 0;
        for (int dx = -12; dx <= 12; dx += 2) {
            for (int dz = -12; dz <= 12; dz += 2) {
                BlockPos p1 = new BlockPos(cx + dx, baseY, cz + dz);
                BlockPos p2 = new BlockPos(cx + dx + 1, baseY, cz + dz);
                level.setBlock(p1, hopperEast, 2);
                level.setBlock(p2, hopperWest, 2);
                level.setBlock(p1.above(), Blocks.FURNACE.defaultBlockState(), 2);
                level.setBlock(p2.above(), Blocks.BARREL.defaultBlockState(), 2);
                placed += 4;
            }
        }
        LOGGER.info("Built deterministic block-entity factory at ({}, {}, {}): {} ticking/storage blocks", cx, baseY, cz, placed);
    }

    private void spawnHorrorStressWave(ServerLevel level, int cx, int cz, int count) {
        List<EntityType<?>> pool = new ArrayList<>();
        String[] preferred = new String[] {
            "born_in_chaos_v1:skeleton_thrasher",
            "born_in_chaos_v1:nightmare_stalker",
            "born_in_chaos_v1:dread_hound",
            "born_in_chaos_v1:decaying_zombie",
            "sons_of_sins:walking_bed",
            "sons_of_sins:wistiver",
            "minecraft:zombie",
            "minecraft:skeleton",
            "minecraft:spider",
            "minecraft:creeper",
            "minecraft:pillager"
        };
        for (String id : preferred) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            EntityType<?> et = rl != null ? ForgeRegistries.ENTITY_TYPES.getValue(rl) : null;
            if (et != null) {
                pool.add(et);
            }
        }
        if (pool.isEmpty()) {
            pool.add(EntityType.ZOMBIE);
        }
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            double angle = (2.0 * Math.PI * i) / count;
            double dist = 12.0 + (i % 5) * 6.0;
            int x = cx + (int) Math.round(Math.cos(angle) * dist);
            int z = cz + (int) Math.round(Math.sin(angle) * dist);
            double y = findSafeYBlocking(level, x, z);
            EntityType<?> type = pool.get(i % pool.size());
            try {
                Entity e = type.create(level);
                if (e != null) {
                    e.moveTo(x + 0.5, y, z + 0.5, (float) (i * 17 % 360), 0f);
                    if (e instanceof Mob mob) {
                        mob.setPersistenceRequired();
                        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()),
                            MobSpawnType.COMMAND, null, null);
                    }
                    if (level.addFreshEntity(e)) {
                        spawned++;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        LOGGER.info("Spawned {} stress mobs around ({}, {}) from {} entity types", spawned, cx, cz, pool.size());
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (!enabled || !initialized || finished) {
            return;
        }
        if (event.phase == TickEvent.Phase.START) {
            tickStartNs = System.nanoTime();
            driveBots(event.getServer());
            return;
        }

        long tickNs = System.nanoTime() - tickStartNs;
        double tickMs = tickNs / 1_000_000.0;

        for (BotSlot slot : bots) {
            drainChannel(slot.channel);
        }

        if (benchTick == warmupTicks && !profilerStarted) {
            startMeasurement();
        }

        if (benchTick >= warmupTicks) {
            int idx = benchTick - warmupTicks;
            if (idx < measureTicks) {
                measuredMspt[idx] = tickMs;
                if ((idx & 15) == 0) {
                    sampleRuntimeStats(event.getServer());
                }
            }
        }

        benchTick++;
        if (benchTick % 200 == 0) {
            LOGGER.info("TurboBench progress: tick {}/{} (last={:.2f}ms, rss={}MB)",
                benchTick, warmupTicks + measureTicks, tickMs, readRssMb());
        }

        if (benchTick >= warmupTicks + measureTicks) {
            finishMeasurement(event.getServer());
        }
    }

    private void driveBots(MinecraftServer server) {
        double t = benchTick;
        for (BotSlot slot : bots) {
            ServerPlayer p = slot.player;
            if (p.isRemoved()) {
                continue;
            }
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            double angle = slot.phase + t * slot.angularSpeed * speedScale;
            double nx = slot.centerX + Math.cos(angle) * slot.radius;
            double nz = slot.centerZ + Math.sin(angle * 0.7) * slot.radius;
            ServerLevel lvl = p.serverLevel();
            double ny = findSafeY(lvl, (int) nx, (int) nz);
            p.absMoveTo(nx, ny, nz, (float) ((angle * 57.3) % 360.0), 0f);
            lvl.getChunkSource().move(p);
        }
        if (benchTick % 200 == 0) {
            server.overworld().setDayTime(15000L);
        }
    }

    private void drainChannel(EmbeddedChannel ch) {
        if (ch == null) {
            return;
        }
        Object msg;
        while ((msg = ch.readOutbound()) != null) {
            if (msg instanceof io.netty.util.ReferenceCounted rc) {
                rc.release();
            }
        }
    }

    private void startMeasurement() {
        profilerStarted = true;
        measureWallStartNs = System.nanoTime();
        measureGcCountStart = totalGcCount();
        measureGcTimeMsStart = totalGcTimeMs();
        measureCpuNsStart = processCpuTimeNs();
        LOGGER.info("TurboBench warmup complete ({} ticks). Starting measurement ({} ticks)...", warmupTicks, measureTicks);
        if (!profilerBin.isEmpty() && !profilerOut.isEmpty()) {
            try {
                long pid = ProcessHandle.current().pid();
                new ProcessBuilder(profilerBin, "start", "-e", "cpu", "-i", "1ms", String.valueOf(pid))
                    .redirectErrorStream(true).start().waitFor();
                LOGGER.info("async-profiler started on PID {}", pid);
            } catch (Throwable t) {
                LOGGER.warn("Failed to start async-profiler: {}", t.toString());
            }
        }
    }

    private void sampleRuntimeStats(MinecraftServer server) {
        long rss = readRssMb();
        if (rss > maxRssMb) {
            maxRssMb = rss;
        }
        long ents = 0;
        long chunks = 0;
        for (ServerLevel lvl : server.getAllLevels()) {
            chunks += lvl.getChunkSource().getLoadedChunksCount();
            for (Entity ignored : lvl.getAllEntities()) {
                ents++;
            }
        }
        sumEntities += ents;
        sumChunks += chunks;
        sampleCount++;
    }

    private void finishMeasurement(MinecraftServer server) {
        finished = true;
        long wallNs = System.nanoTime() - measureWallStartNs;
        long gcCount = totalGcCount() - measureGcCountStart;
        long gcTimeMs = totalGcTimeMs() - measureGcTimeMsStart;
        long cpuNs = processCpuTimeNs() - measureCpuNsStart;

        if (!profilerBin.isEmpty() && !profilerOut.isEmpty()) {
            try {
                long pid = ProcessHandle.current().pid();
                new ProcessBuilder(profilerBin, "stop", "-o", "collapsed", "-f", profilerOut, String.valueOf(pid))
                    .redirectErrorStream(true).start().waitFor();
                String htmlOut = profilerOut.replaceAll("\\.txt$", ".html");
                LOGGER.info("async-profiler collapsed stacks saved to {}", profilerOut);
            } catch (Throwable t) {
                LOGGER.warn("Failed to stop async-profiler: {}", t.toString());
            }
        }

        double[] sorted = Arrays.copyOf(measuredMspt, measuredMspt.length);
        Arrays.sort(sorted);
        double sum = 0.0;
        int over50 = 0;
        for (double v : sorted) {
            sum += v;
            if (v > 50.0) {
                over50++;
            }
        }
        double mean = sum / sorted.length;
        double p50 = percentile(sorted, 0.50);
        double p90 = percentile(sorted, 0.90);
        double p95 = percentile(sorted, 0.95);
        double p99 = percentile(sorted, 0.99);
        double max = sorted[sorted.length - 1];
        double effectiveTps = Math.min(20.0, 1000.0 / Math.max(mean, 0.001));
        double wallSec = wallNs / 1_000_000_000.0;
        double avgCpuCores = cpuNs / (double) Math.max(wallNs, 1L);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("players", bots.size());
        result.put("warmup_ticks", warmupTicks);
        result.put("measure_ticks", measureTicks);
        result.put("wall_seconds", round2(wallSec));
        result.put("mean_mspt", round3(mean));
        result.put("p50_mspt", round3(p50));
        result.put("p90_mspt", round3(p90));
        result.put("p95_mspt", round3(p95));
        result.put("p99_mspt", round3(p99));
        result.put("max_mspt", round3(max));
        result.put("effective_tps", round2(effectiveTps));
        result.put("pct_ticks_over_50ms", round2(100.0 * over50 / sorted.length));
        result.put("avg_cpu_cores_used", round2(avgCpuCores));
        result.put("peak_rss_mb", maxRssMb);
        result.put("end_rss_mb", readRssMb());
        result.put("heap_used_mb", (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024));
        result.put("heap_max_mb", Runtime.getRuntime().maxMemory() / (1024 * 1024));
        result.put("gc_count", gcCount);
        result.put("gc_time_ms", gcTimeMs);
        result.put("avg_entities", sampleCount > 0 ? Math.round((double) sumEntities / sampleCount) : 0);
        result.put("avg_loaded_chunks", sampleCount > 0 ? Math.round((double) sumChunks / sampleCount) : 0);
        result.put("java_version", System.getProperty("java.vm.name") + " " + System.getProperty("java.version"));

        try {
            File f = new File(outPath);
            if (f.getParentFile() != null) {
                f.getParentFile().mkdirs();
            }
            Gson gson = new GsonBuilder().setPrettyPrinting().create();
            try (FileWriter fw = new FileWriter(f)) {
                gson.toJson(result, fw);
            }
            LOGGER.info("TURBOBENCH_RESULT {}", gson.toJson(result));
        } catch (Throwable t) {
            LOGGER.error("Failed writing result JSON: {}", t.toString(), t);
        }

        server.halt(false);
    }

    private static double percentile(double[] sorted, double p) {
        int idx = (int) Math.min(sorted.length - 1, Math.floor(p * sorted.length));
        return sorted[idx];
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static long totalGcCount() {
        long s = 0;
        for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) {
            long c = b.getCollectionCount();
            if (c > 0) s += c;
        }
        return s;
    }

    private static long totalGcTimeMs() {
        long s = 0;
        for (GarbageCollectorMXBean b : ManagementFactory.getGarbageCollectorMXBeans()) {
            long t = b.getCollectionTime();
            if (t > 0) s += t;
        }
        return s;
    }

    private static long processCpuTimeNs() {
        var os = ManagementFactory.getOperatingSystemMXBean();
        if (os instanceof com.sun.management.OperatingSystemMXBean sunOs) {
            return sunOs.getProcessCpuTime();
        }
        return 0L;
    }

    private static long readRssMb() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
                if (line.startsWith("VmRSS:")) {
                    String[] parts = line.trim().split("\\s+");
                    return Long.parseLong(parts[1]) / 1024L;
                }
            }
        } catch (Throwable ignored) {
        }
        return 0L;
    }
}
