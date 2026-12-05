package com.pixy.superhero;

import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

/** Every superhero ability implements this. Register it in {@link AbilityRegistry}. */
public interface Ability {
    /** Command id, e.g. "sonicpunch" -> /superhero sonicpunch ... */
    String id();

    /** @param forcedTarget optional; null = ability picks its own target. Returns false if it could not start. */
    boolean tryStart(ServerWorld world, LivingEntity attacker, ServerPlayerEntity forcedTarget);

    /** Called once per server tick (END_SERVER_TICK). */
    void tick(MinecraftServer server);

    /** Server stopping / reload: restore every entity this ability touched. */
    void shutdown();
}
