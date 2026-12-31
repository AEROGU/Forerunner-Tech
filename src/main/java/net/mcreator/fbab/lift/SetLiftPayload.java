package net.mcreator.fbab.lift;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** El jugador ha elegido otra altura, distancia o velocidad en la interfaz de un elevador. La 3.0.0 usaba "set_gravity_lift", sin velocidad. */
public record SetLiftPayload(BlockPos pos, int height, int forward, int speed) implements CustomPacketPayload {
	public static final Type<SetLiftPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "configure_gravity_lift"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SetLiftPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, SetLiftPayload::pos, ByteBufCodecs.VAR_INT, SetLiftPayload::height, ByteBufCodecs.VAR_INT, SetLiftPayload::forward,
			ByteBufCodecs.VAR_INT, SetLiftPayload::speed, SetLiftPayload::new);

	@Override
	public Type<SetLiftPayload> type() {
		return TYPE;
	}

	/** El cliente puede enviar cualquier cosa: solo vale si el jugador llega al elevador y puede construir. */
	void handle(ServerPlayer player) {
		if (player.mayBuild() && player.level().isLoaded(pos) && player.canInteractWithBlock(pos, 4) && player.level().getBlockEntity(pos) instanceof LiftBlockEntity lift)
			lift.configure(height, forward, speed);
	}
}
