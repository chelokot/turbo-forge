package dev.chelokot.turboforge;

import com.mojang.brigadier.CommandDispatcher;
import dev.chelokot.turboforge.engine.EventBusTurboOptimizer;
import dev.chelokot.turboforge.engine.PlayerPositionCache;
import dev.chelokot.turboforge.engine.RustSpatialEngine;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicLong;

@Mod("turboforge")
public class TurboForgeMod {
    public static final Logger LOGGER = LoggerFactory.getLogger("TurboForge");
    public static final TurboConfig CONFIG = new TurboConfig();

    public static final AtomicLong AI_TICKS_SAVED = new AtomicLong();
    public static final AtomicLong ENTITY_TICKS_SAVED = new AtomicLong();
    public static final AtomicLong LIVING_EVENTS_SAVED = new AtomicLong();
    public static final AtomicLong BE_TICKS_SAVED = new AtomicLong();
    public static final AtomicLong SPAWN_CHECKS_SAVED = new AtomicLong();
    public static final AtomicLong HOPPER_SLEEPS = new AtomicLong();
    public static final AtomicLong PUSH_CHECKS_SAVED = new AtomicLong();
    public static final AtomicLong CHUNK_TICKS_SAVED = new AtomicLong();
    public static final AtomicLong RUST_CHUNK_HITS = new AtomicLong();

    private final EventBusTurboOptimizer eventBusOptimizer = new EventBusTurboOptimizer();
    private final RustSpatialEngine spatialEngine = new RustSpatialEngine();
    private long tickCounter = 0;

    public TurboForgeMod() {
        MinecraftForge.EVENT_BUS.register(this);
        LOGGER.info("TurboForge initialized (nativeLoaded={}, eventBusGuards={}, adaptiveAi={}, spawnerOpt={}, hopperSleep={})",
            NativeBridge.isLoaded(), CONFIG.enableEventBusGuards, CONFIG.enableAdaptiveAi,
            CONFIG.enableNaturalSpawnerOpt, CONFIG.enableHopperSleep);
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        if (CONFIG.enableEventBusGuards) {
            eventBusOptimizer.install();
        }
    }

    @SubscribeEvent
    public void onEntityJoin(EntityJoinLevelEvent event) {
        if (CONFIG.enableEventBusGuards) {
            eventBusOptimizer.onEntityJoin(event);
        }
    }

    @SubscribeEvent
    public void onEntityLeave(EntityLeaveLevelEvent event) {
        if (CONFIG.enableEventBusGuards) {
            eventBusOptimizer.onEntityLeave(event);
        }
    }

    @SubscribeEvent
    public void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel sl) {
            PlayerPositionCache.clear(sl);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        tickCounter++;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            PlayerPositionCache.update(level);
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        long[] nt = NativeBridge.isLoaded() ? NativeBridge.telemetry() : new long[6];
        LOGGER.info(
            "TURBOFORGE_SUMMARY native={} skipped_mhv={} skipped_anim={} skipped_boh_tape={} skipped_void={} entity_saved={} ai_saved={} push_saved={} living_ev_saved={} be_saved={} chunk_ticks_saved={} spawn_saved={} hopper_sleeps={} rust_lz4_chunks={} rust_chunk_hits={} rust_raw_kb={} rust_comp_kb={}",
            NativeBridge.isLoaded(),
            EventBusTurboOptimizer.SKIPPED_MHV.get(),
            EventBusTurboOptimizer.SKIPPED_ANIM_FACTORY.get(),
            EventBusTurboOptimizer.SKIPPED_BOH_TAPE.get(),
            EventBusTurboOptimizer.SKIPPED_VOIDSCAPE.get(),
            ENTITY_TICKS_SAVED.get(),
            AI_TICKS_SAVED.get(),
            PUSH_CHECKS_SAVED.get(),
            LIVING_EVENTS_SAVED.get(),
            BE_TICKS_SAVED.get(),
            CHUNK_TICKS_SAVED.get(),
            SPAWN_CHECKS_SAVED.get(),
            HOPPER_SLEEPS.get(),
            nt.length > 3 ? nt[3] : 0,
            RUST_CHUNK_HITS.get(),
            nt.length > 5 ? nt[5] / 1024 : 0,
            nt.length > 4 ? nt[4] / 1024 : 0
        );
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("turboforge")
            .requires(src -> src.hasPermission(2))
            .then(Commands.literal("status").executes(ctx -> {
                long[] nt = NativeBridge.isLoaded() ? NativeBridge.telemetry() : new long[6];
                String msg = String.format(
                    "TurboForge [native=%s] | EventBus skipped: MHV=%d Anim=%d BoH=%d | AI=%d LivingEv=%d BE=%d Spawn=%d Hopper=%d | Rust spatial(reb=%d q=%d) lz4Chunks=%d hits=%d (raw=%dKB->comp=%dKB)",
                    NativeBridge.isLoaded(),
                    EventBusTurboOptimizer.SKIPPED_MHV.get(),
                    EventBusTurboOptimizer.SKIPPED_ANIM_FACTORY.get(),
                    EventBusTurboOptimizer.SKIPPED_BOH_TAPE.get(),
                    AI_TICKS_SAVED.get(),
                    LIVING_EVENTS_SAVED.get(),
                    BE_TICKS_SAVED.get(),
                    SPAWN_CHECKS_SAVED.get(),
                    HOPPER_SLEEPS.get(),
                    nt.length > 0 ? nt[0] : 0,
                    nt.length > 1 ? nt[1] : 0,
                    nt.length > 3 ? nt[3] : 0,
                    RUST_CHUNK_HITS.get(),
                    nt.length > 5 ? nt[5] / 1024 : 0,
                    nt.length > 4 ? nt[4] / 1024 : 0
                );
                ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                return 1;
            })));
    }
}
