package net.mcreator.fbab.shield;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** Una luz ha recibido un golpe: el cliente dibuja la onda que sale de ese punto. strength va de 0 a 1. */
public record LightHitPayload(BlockPos pos, Direction side, Vec3 point, float strength) implements CustomPacketPayload {
	public static final Type<LightHitPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "light_hit"));
	public static final StreamCodec<RegistryFriendlyByteBuf, LightHitPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, LightHitPayload::pos, Direction.STREAM_CODEC, LightHitPayload::side, ByteBufCodecs.fromCodec(Vec3.CODEC), LightHitPayload::point,
			ByteBufCodecs.FLOAT, LightHitPayload::strength, LightHitPayload::new);

	@Override
	public Type<LightHitPayload> type() {
		return TYPE;
	}
}
