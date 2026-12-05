package com.pixy.superhero.sonic;

import com.pixy.superhero.SonicConfig;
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
import java.util.Set;

/**
 * Budgeted crater digger. The whole ellipsoid is precomputed once as a sorted list of packed offsets
 * (centre outwards, so the crater visibly expands like a shockwave) and then consumed
 * cfg.blocksPerTick blocks per server tick. No neighbour updates are triggered (fast, no lag spikes).
 */
public final class TerrainDestroyer {
    private final ServerWorld world;
    private final LivingEntity source;
    private final SonicConfig cfg = SonicConfig.get();
    private final int cx, cy, cz;
    private final long[] keys;
    private final String dim;
    private final Set<String> blacklist;
    private final Map<Block, Boolean> blockOk = new IdentityHashMap<>();
    private int cursor;
    private int lastH2;

    public TerrainDestroyer(ServerWorld world, LivingEntity source, BlockPos center) {
        this.world = world;
        this.source = source;
        this.cx = center.getX();
        this.cy = center.getY();
        this.cz = center.getZ();
        this.dim = world.getRegistryKey().getValue().toString();
        this.blacklist = new HashSet<>(cfg.blacklistedBlocks);

        int r = cfg.craterRadius;
        int v = cfg.craterVerticalRadius;
        int top = cfg.destroyAbove ? v : 0;
        double r2 = (double) r * r;
        double v2 = (double) v * v;

        long[] buf = new long[(2 * r + 1) * (2 * r + 1) * (v + top + 1)];
        int n = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int h2 = dx * dx + dz * dz;
                if (h2 > r * r) continue;
                for (int dy = -v; dy <= top; dy++) {
                    if (h2 / r2 + (dy * dy) / v2 > 1.0) continue;
                    // sort key: horizontal distance first, then height
                    buf[n++] = ((long) h2 << 24) | ((long) (dy + 64) << 14) | ((long) (dx + 64) << 7) | (long) (dz + 64);
                }
            }
        }
        this.keys = Arrays.copyOf(buf, n);
        Arrays.sort(this.keys);
    }

    /** @return true when the crater is finished. */
    public boolean tick() {
        int budget = cfg.blocksPerTick;
        int scans = budget * 4;          // air costs nothing, but scanning is capped too
        int debris = 0;
        int startCursor = cursor;
        BlockPos.Mutable m = new BlockPos.Mutable();

        while (cursor < keys.length && budget > 0 && scans-- > 0) {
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

            if (debris < 10 && (cursor & 15) == 0 && cfg.maxParticlesPerTick > 0) {
                debris++;
                world.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                        m.getX() + 0.5, m.getY() + 1.0, m.getZ() + 0.5, 4, 0.3, 0.3, 0.3, 0.15);
            }

            if (cfg.dropBlocks) {
                world.breakBlock(m, true, source);
            } else {
                world.setBlockState(m, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        }

        // expanding dust ring at the current crater edge (capped)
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
        return cursor >= keys.length;
    }

    private boolean eligible(BlockState state, BlockPos pos) {
        Block block = state.getBlock();
        Boolean ok = blockOk.get(block);
        if (ok == null) {
            ok = !blacklist.contains(Registries.BLOCK.getId(block).toString())
                    && !(block instanceof FluidBlock && !cfg.destroyFluids)
                    && !(cfg.protectBlockEntities && state.hasBlockEntity());
            blockOk.put(block, ok);
        }
        if (!ok) return false;
        float hardness = state.getHardness(world, pos);
        if (hardness < 0 || hardness > cfg.maxBlockHardness) return false; // bedrock etc. = -1
        return !SonicProtection.isProtected(world, dim, pos);
    }
}
