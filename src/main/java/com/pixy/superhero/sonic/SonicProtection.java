package com.pixy.superhero.sonic;

import com.pixy.superhero.SonicConfig;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiPredicate;

/**
 * Protected-region support. Two layers:
 *  1. regions in the JSON config,
 *  2. HOOKS - claim/protection mods (or your own code) add a predicate that returns true for "protected":
 *     SonicProtection.HOOKS.add((world, pos) -> MyClaims.isClaimed(world, pos));
 */
public final class SonicProtection {
    public static final List<BiPredicate<ServerWorld, BlockPos>> HOOKS = new CopyOnWriteArrayList<>();

    private SonicProtection() {}

    public static boolean isProtected(ServerWorld world, String dimId, BlockPos pos) {
        for (SonicConfig.Region r : SonicConfig.get().protectedRegions) {
            if (r.dimension.equals(dimId)
                    && pos.getX() >= r.minX && pos.getX() <= r.maxX
                    && pos.getY() >= r.minY && pos.getY() <= r.maxY
                    && pos.getZ() >= r.minZ && pos.getZ() <= r.maxZ) {
                return true;
            }
        }
        for (BiPredicate<ServerWorld, BlockPos> hook : HOOKS) {
            if (hook.test(world, pos)) return true;
        }
        return false;
    }
}
