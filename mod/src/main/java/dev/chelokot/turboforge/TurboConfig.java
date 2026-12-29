package dev.chelokot.turboforge;

public final class TurboConfig {
    public final boolean enableEventBusGuards = boolProp("turboforge.eventBusGuards", true);
    public final boolean enableAdaptiveAi = boolProp("turboforge.adaptiveAi", true);
    public final boolean enableNaturalSpawnerOpt = boolProp("turboforge.spawnerOpt", true);
    public final boolean enableHopperSleep = boolProp("turboforge.hopperSleep", true);
    public final boolean enableFluidBudget = boolProp("turboforge.fluidBudget", true);
    public final boolean enableRustSpatial = boolProp("turboforge.rustSpatial", true);
    public final boolean enableRustChunkCache = boolProp("turboforge.rustChunkCache", true);

    public final int aiFullRateDistSq = sq(intProp("turboforge.aiFullDist", 20));
    public final int aiHalfRateDistSq = sq(intProp("turboforge.aiHalfDist", 36));
    public final int entityFullRateDistSq = sq(intProp("turboforge.entityFullDist", 20));
    public final int entityHalfRateDistSq = sq(intProp("turboforge.entityHalfDist", 36));
    public final int entityQuarterRateDistSq = sq(intProp("turboforge.entityQuarterDist", 52));
    public final int spawnerInterval = Math.max(1, intProp("turboforge.spawnerInterval", 8));
    public final int spawnerMaxDistSq = sq(intProp("turboforge.spawnerMaxDist", 80));
    public final int hopperIdleSleepTicks = Math.max(1, intProp("turboforge.hopperSleepTicks", 8));
    public final int fluidTicksPerTick = Math.max(8, intProp("turboforge.fluidTicksPerTick", 48));

    private static boolean boolProp(String key, boolean def) {
        return Boolean.parseBoolean(System.getProperty(key, Boolean.toString(def)));
    }

    private static int intProp(String key, int def) {
        try {
            return Integer.parseInt(System.getProperty(key, Integer.toString(def)));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int sq(int v) {
        return v * v;
    }
}
