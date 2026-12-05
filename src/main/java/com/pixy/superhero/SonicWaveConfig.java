package com.pixy.superhero;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * config/superhero_sonic_wave.json  (/superhero reload re-reads it).
 * Block rules (blacklist, max hardness, protected regions, fluids, block entities) are shared with
 * superhero_sonic_punch.json so protection is configured in one place.
 */
public class SonicWaveConfig {
    // --- shockwave ---
    public double shockwaveSpeed = 4.0;      // blocks per tick (4.0 = 80 blocks/s)
    public double shockwaveRange = 96.0;     // max travel distance in blocks
    public double shockwaveSize = 1.6;       // ring radius for visuals AND hit width
    public double snapToGroundDistance = 12; // at max range, impact on ground if it is within this many blocks below

    // --- damage / knockback ---
    public float damage = 40.0f;
    public double knockbackHorizontal = 2.5;
    public double knockbackVertical = 0.8;

    // --- crater ---
    public boolean terrainDestruction = true;
    public int craterRadius = 20;            // max 40
    public int craterDepth = 8;              // max 30
    public int craterUpClear = 5;            // clears terrain above the centre up to this height (0 = only dig down)
    public double irregularity = 0.18;       // 0 = perfect circle, 0.35 = very ragged edge
    public int maxBlocks = 15000;            // hard limit of blocks removed per impact
    public int blocksPerTick = 1200;         // performance budget

    // --- animation / misc ---
    public int animationTicks = 24;          // windup length (20 ticks = 1 s)
    public int cooldownTicks = 60;
    public int maxActiveWaves = 16;
    public int maxParticlesPerTick = 40;
    public int shakeRange = 48;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static SonicWaveConfig instance = new SonicWaveConfig();

    public static SonicWaveConfig get() { return instance; }

    public static void load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("superhero_sonic_wave.json");
        SonicWaveConfig cfg = new SonicWaveConfig();
        try {
            if (Files.exists(path)) {
                SonicWaveConfig read = GSON.fromJson(Files.readString(path), SonicWaveConfig.class);
                if (read != null) cfg = read;
            }
            cfg.clamp();
            Files.writeString(path, GSON.toJson(cfg));
        } catch (Exception e) {
            SuperheroMod.LOGGER.error("Could not read/write {} - using defaults", path, e);
            cfg = new SonicWaveConfig();
        }
        instance = cfg;
    }

    private void clamp() {
        shockwaveSpeed = Math.max(0.5, Math.min(8.0, shockwaveSpeed));
        shockwaveRange = Math.max(5, Math.min(300, shockwaveRange));
        shockwaveSize = Math.max(0.5, Math.min(5, shockwaveSize));
        snapToGroundDistance = Math.max(0, Math.min(32, snapToGroundDistance));
        craterRadius = Math.max(2, Math.min(40, craterRadius));
        craterDepth = Math.max(1, Math.min(30, craterDepth));
        craterUpClear = Math.max(0, Math.min(10, craterUpClear));
        irregularity = Math.max(0.0, Math.min(0.35, irregularity));
        maxBlocks = Math.max(100, Math.min(200000, maxBlocks));
        blocksPerTick = Math.max(50, Math.min(20000, blocksPerTick));
        animationTicks = Math.max(10, Math.min(100, animationTicks));
        cooldownTicks = Math.max(0, cooldownTicks);
        maxActiveWaves = Math.max(1, Math.min(100, maxActiveWaves));
        maxParticlesPerTick = Math.max(0, Math.min(500, maxParticlesPerTick));
    }
}
