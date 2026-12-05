package com.pixy.superhero.sonic;

import com.pixy.superhero.SonicConfig;
import com.pixy.superhero.SonicWaveConfig;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FluidBlock;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Irregular bowl-shaped crater: noisy radius (ragged rim), parabolic depth profile (deep centre),
 * jittered floor, partial clearing above the centre. Blocks are removed centre-outward,
 * cfg.blocksPerTick per tick, never more than cfg.maxBlocks in total.
 */
public final class CraterDestroyer {
    private final ServerWorld world;
    private final LivingEntity source;
    private final SonicConfig rules = SonicConfig.get();
    private final SonicWaveConfig cfg = SonicWaveConfig.get();
    private final int cx, cy, cz;
    private final long[] keys;
    private final String dim;
    private final Set<String> blacklist;
    private final Map<Block, Boolean> blockOk = new IdentityHashMap<>();
    private int cursor, removed, lastH2;

    public CraterDestroyer(ServerWorld world, LivingEntity source, BlockPos center) {
        this.world = world;
        this.source = source;
        this.cx = center.getX();
        this.cy = center.getY();
        this.cz = center.getZ();
        this.dim = world.getRegistryKey().getValue().toString();
        this.blacklist = new HashSet<>(rules.blacklistedBlocks);

        int R = cfg.craterRadius, D = cfg.craterDepth, UP = cfg.craterUpClear;
        double irr = cfg.irregularity;
        int seed = (int) (center.asLong() ^ (center.asLong() >>> 32));
        Random rnd = new Random(seed);
        double s1 = rnd.nextDouble() * 6.2832, s2 = rnd.nextDouble() * 6.2832, s3 = rnd.nextDouble() * 6.2832;
        int maxR = (int) Math.ceil(R * (1.0 + irr));

        long[] buf = new long[(2 * maxR + 1) * (2 * maxR + 1) * (D + UP + 3)];
        int n = 0;
        for (int dx = -maxR; dx <= maxR; dx++) {
            for (int dz = -maxR; dz <= maxR; dz++) {
                int h2 = dx * dx + dz * dz;
                double d = Math.sqrt(h2);
                double ang = Math.atan2(dz, dx);
                double noise = 0.5 * Math.sin(3 * ang + s1) + 0.3 * Math.sin(5 * ang + s2) + 0.2 * Math.sin(9 * ang + s3);
                double rn = R * (1.0 + irr * noise);   // ragged rim
                if (d > rn) continue;
                double t = d / rn;
                if (t > 0.85 && hash(dx, dz, seed, 1) < (t - 0.85) / 0.15 * 0.5) continue; // broken edge
                double depth = D * (1.0 - t * t) + (hash(dx, dz, seed, 2) - 0.5) * 1.6 * t; // deep centre, uneven floor
                int down = (int) Math.round(Math.max(0, depth));
                int up = (int) Math.round(UP * (1.0 - t));
                for (int dy = -down; dy <= up; dy++) {
                    buf[n++] = ((long) h2 << 24) | ((long) (dy + 64) << 14) | ((long) (dx + 64) << 7) | (long) (dz + 64);
                }
            }
        }
        this.keys = Arrays.copyOf(buf, n);
        Arrays.sort(this.keys);
    }

    private static double hash(int x, int z, int seed, int salt) {
        int h = x * 73856093 ^ z * 19349663 ^ seed * 83492791 ^ salt * 668265263;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return (h & 0xFFFF) / 65536.0;
    }

    /** @return true when the crater is finished. */
    public boolean tick() {
        int budget = cfg.blocksPerTick;
        int scans = budget * 4;
        int debris = 0;
        int startCursor = cursor;
        BlockPos.Mutable m = new BlockPos.Mutable();

        while (cursor < keys.length && budget > 0 && scans-- > 0 && removed < cfg.maxBlocks) {
            long k = keys[cursor++];
            int dz = (int) (k & 127) - 64;
            int dx = (int) ((k >> 7) & 127) - 64;
            int dy = (int) ((k >> 14) & 127) - 64;
            lastH2 = (int) (k >> 24);

            m.set(cx + dx, cy + dy, cz + dz);
            if (world.isOutOfHeightLimit(m.getY())) continue;
            if (!world.getChunkManager().isChunkLoaded(m.getX() >> 4, m.getZ() >> 4)) continue;

            BlockState state = world.getBlockState(m);
            if (state.isAir() || !eligible(state, m)) continue;
            budget--;
            removed++;

            if (debris < 10 && (cursor & 15) == 0 && cfg.maxParticlesPerTick > 0) {
                debris++;
                world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                        m.getX() + 0.5, m.getY() + 1.0, m.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.18);
            }
            world.setBlockState(m, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
        }

        if (cursor > startCursor && cfg.maxParticlesPerTick > 0) {
            double radius = Math.sqrt(lastH2);
            int points = Math.min(24, cfg.maxParticlesPerTick / 2);
            for (int i = 0; i < points; i++) {
                double ang = Math.PI * 2 * i / points;
                world.spawnParticles(ParticleTypes.CLOUD,
                        cx + 0.5 + Math.cos(ang) * radius, cy + 1.2, cz + 0.5 + Math.sin(ang) * radius,
                        1, 0.1, 0.3, 0.1, 0.03);
            }
        }
        return cursor >= keys.length || removed >= cfg.maxBlocks;
    }

    private boolean eligible(BlockState state, BlockPos pos) {
        Block block = state.getBlock();
        Boolean ok = blockOk.get(block);
        if (ok == null) {
            ok = !blacklist.contains(Registries.BLOCK.getId(block).toString())
                    && !(block instanceof FluidBlock && !rules.destroyFluids)
                    && !(rules.protectBlockEntities && state.hasBlockEntity());
            blockOk.put(block, ok);
        }
        if (!ok) return false;
        float hardness = state.getHardness(world, pos);
        if (hardness < 0 || hardness > rules.maxBlockHardness) return false; // bedrock etc.
        return !SonicProtection.isProtected(world, dim, pos);
    }
}
