package net.mcreator.fbab.dome;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** El jugador ha elegido otro radio en la interfaz de un emisor de domo. */
public record SetDomeRadiusPayload(BlockPos pos, int radius) implements CustomPacketPayload {
	public static final Type<SetDomeRadiusPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "set_dome_radius"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SetDomeRadiusPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, SetDomeRadiusPayload::pos, ByteBufCodecs.VAR_INT, SetDomeRadiusPayload::radius, SetDomeRadiusPayload::new);

	@Override
	public Type<SetDomeRadiusPayload> type() {
		return TYPE;
	}

	/** El cliente puede enviar cualquier cosa: solo vale si el jugador llega al emisor y puede construir. */
	void handle(ServerPlayer player) {
		if (player.mayBuild() && player.level().isLoaded(pos) && player.canInteractWithBlock(pos, 4) && player.level().getBlockEntity(pos) instanceof DomeEmitterBlockEntity emitter)
			emitter.setRadius(radius);
	}
}
