package com.pixy.superhero;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** config/superhero_sonic_punch.json (created on first start, /superhero reload re-reads it). */
public class SonicConfig {
    // --- targeting ---
    public double targetingRange = 48.0;
    public boolean requireLineOfSight = true;
    public boolean ignoreCreativeAndSpectator = true;

    // --- timings (ticks, 20 = 1 s) ---
    public int lockTicks = 20;
    public int prepTicks = 14;
    public int maxDashTicks = 60;
    public int cooldownTicks = 200;

    // --- attack style ---
    public String mode = "DASH";             // DASH = original supersonic flight + crater on miss, RUSH = run up and punch in the face
    public double rushSpeed = 1.8;           // blocks per tick while running up to the target
    public double punchRange = 1.6;          // stop this close to the target (centre to centre)
    public int rushStartDelayTicks = 3;      // tiny lock-on delay before the rush starts
    public int punchHitDelayTicks = 3;       // ticks between arm swing start and the hit landing
    public double punchReach = 3.5;          // target must still be this close when the punch lands

    // --- dash / hit (DASH mode) ---
    public double dashSpeed = 3.0;          // blocks per tick (3.0 = 60 blocks/s)
    public double overshootDistance = 14.0; // how far past the target's locked position the dash continues
    public double hitRadius = 1.2;          // extra reach around the attacker's hitbox

    // --- damage / knockback ---
    public float damage = 100.0f;
    public double knockbackHorizontal = 3.5; // blocks/tick launch speed (~10x that in distance)
    public double knockbackVertical = 1.0;

    // --- terrain destruction on a miss ---
    public boolean terrainDestruction = true;
    public int craterRadius = 20;           // horizontal radius, max 48
    public int craterVerticalRadius = 10;   // how deep/high the crater ellipsoid reaches, max 48
    public boolean destroyAbove = true;     // also clear terrain above the impact point
    public int blocksPerTick = 1500;        // performance budget
    public double maxBlockHardness = 20.0;  // obsidian (50) and tougher are kept
    public boolean protectBlockEntities = true;
    public boolean destroyFluids = false;
    public boolean dropBlocks = false;      // true = item drops (laggy)

    // --- effects ---
    public int maxParticlesPerTick = 60;
    public int shakeRange = 48;

    public List<String> blacklistedBlocks = new ArrayList<>(List.of(
            "minecraft:bedrock", "minecraft:barrier", "minecraft:command_block",
            "minecraft:chain_command_block", "minecraft:repeating_command_block",
            "minecraft:structure_block", "minecraft:jigsaw", "minecraft:end_portal",
            "minecraft:end_portal_frame", "minecraft:nether_portal",
            "minecraft:reinforced_deepslate", "minecraft:spawner", "minecraft:trial_spawner",
            "minecraft:vault"));

    public List<Region> protectedRegions = new ArrayList<>();

    public static class Region {
        public String dimension = "minecraft:overworld";
        public int minX, minY, minZ, maxX, maxY, maxZ;
    }

    // ------------------------------------------------------------------
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static SonicConfig instance = new SonicConfig();

    public static SonicConfig get() { return instance; }

    public static void load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("superhero_sonic_punch.json");
        SonicConfig cfg = new SonicConfig();
        try {
            if (Files.exists(path)) {
                SonicConfig read = GSON.fromJson(Files.readString(path), SonicConfig.class);
                if (read != null) cfg = read;
            }
            cfg.clamp();
            Files.writeString(path, GSON.toJson(cfg));
        } catch (Exception e) {
            SuperheroMod.LOGGER.error("Could not read/write {} - using defaults", path, e);
            cfg = new SonicConfig();
        }
        instance = cfg;
    }

    private void clamp() {
        targetingRange = Math.max(4, Math.min(256, targetingRange));
        lockTicks = Math.max(2, Math.min(200, lockTicks));
        prepTicks = Math.max(4, Math.min(200, prepTicks));
        maxDashTicks = Math.max(5, Math.min(400, maxDashTicks));
        cooldownTicks = Math.max(0, cooldownTicks);
        if (mode == null || !(mode.equalsIgnoreCase("RUSH") || mode.equalsIgnoreCase("DASH"))) mode = "DASH";
        rushSpeed = Math.max(0.3, Math.min(4.0, rushSpeed));
        punchRange = Math.max(0.8, Math.min(3.0, punchRange));
        rushStartDelayTicks = Math.max(0, Math.min(40, rushStartDelayTicks));
        punchHitDelayTicks = Math.max(1, Math.min(10, punchHitDelayTicks));
        punchReach = Math.max(1.5, Math.min(8.0, punchReach));
        dashSpeed = Math.max(0.5, Math.min(8.0, dashSpeed));
        overshootDistance = Math.max(2, Math.min(128, overshootDistance));
        hitRadius = Math.max(0.3, Math.min(5, hitRadius));
        craterRadius = Math.max(1, Math.min(48, craterRadius));
        craterVerticalRadius = Math.max(1, Math.min(48, craterVerticalRadius));
        blocksPerTick = Math.max(50, Math.min(20000, blocksPerTick));
        maxParticlesPerTick = Math.max(0, Math.min(500, maxParticlesPerTick));
        if (blacklistedBlocks == null) blacklistedBlocks = new ArrayList<>();
        if (protectedRegions == null) protectedRegions = new ArrayList<>();
    }
}
