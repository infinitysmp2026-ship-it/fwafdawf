package com.pixy.superhero.sonic;

import com.pixy.superhero.SuperheroMod;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Server -> client. Tells nearby clients which animation state an entity entered
 * (kind = SonicPunchAbility.State ordinal) and, when intensity > 0, to shake the camera
 * around (x, y, z). Clients without the mod simply never receive it.
 */
public record SonicFxPayload(int entityId, int kind, double x, double y, double z, float intensity)
        implements CustomPayload {

    public static final Id<SonicFxPayload> ID =
            new Id<>(Identifier.of(SuperheroMod.MOD_ID, "sonic_fx"));

    public static final PacketCodec<RegistryByteBuf, SonicFxPayload> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, SonicFxPayload::entityId,
            PacketCodecs.VAR_INT, SonicFxPayload::kind,
            PacketCodecs.DOUBLE, SonicFxPayload::x,
            PacketCodecs.DOUBLE, SonicFxPayload::y,
            PacketCodecs.DOUBLE, SonicFxPayload::z,
            PacketCodecs.FLOAT, SonicFxPayload::intensity,
            SonicFxPayload::new);

    @Override
    public Id<? extends CustomPayload> getId() { return ID; }
}
