package com.pixy.superhero.client;

import com.pixy.superhero.sonic.SonicFxPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.network.ClientPlayerEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Client side: receives animation-state events and shakes the camera for nearby players.
 * STATES (entityId -> SonicPunchAbility.State ordinal) is the hook for a future render mixin /
 * GeckoLib-style limb animation (arm wind-up, punch extension).
 */
public class SuperheroClient implements ClientModInitializer {
    public static final Map<Integer, Integer> STATES = new HashMap<>();

    private static final Random RNG = new Random();
    private static float shakeTicks, shakeTotal, shakeStrength, offYaw, offPitch;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(SonicFxPayload.ID, (payload, context) -> {
            if (payload.kind() == 0) STATES.remove(payload.entityId());
            else STATES.put(payload.entityId(), payload.kind());

            if (payload.intensity() > 0f && context.player() != null) {
                double dx = context.player().getX() - payload.x();
                double dy = context.player().getY() - payload.y();
                double dz = context.player().getZ() - payload.z();
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                float falloff = (float) Math.max(0.0, 1.0 - dist / 48.0);
                float s = payload.intensity() * falloff;
                if (s > 0.02f) {
                    shakeStrength = Math.max(shakeStrength * (shakeTicks / Math.max(1f, shakeTotal)), s * 3.0f);
                    shakeTotal = 16 + 10 * payload.intensity();
                    shakeTicks = shakeTotal;
                }
            }
        });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            ClientPlayerEntity p = mc.player;
            if (p == null) { STATES.clear(); shakeTicks = 0; offYaw = offPitch = 0; return; }
            // undo last tick's jitter so the shake never drifts the real view direction
            p.setYaw(p.getYaw() - offYaw);
            p.setPitch(p.getPitch() - offPitch);
            offYaw = offPitch = 0;
            if (shakeTicks > 0) {
                float s = shakeStrength * (shakeTicks / shakeTotal);
                offYaw = (RNG.nextFloat() - 0.5f) * 2f * s;
                offPitch = (RNG.nextFloat() - 0.5f) * 2f * s;
                p.setYaw(p.getYaw() + offYaw);
                p.setPitch(p.getPitch() + offPitch);
                shakeTicks--;
            }
        });
    }
}
