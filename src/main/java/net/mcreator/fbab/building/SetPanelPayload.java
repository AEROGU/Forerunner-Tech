package net.mcreator.fbab.building;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** El jugador ha elegido si un panel funciona como palanca o como boton, el estado base del boton y cuantos segundos tarda en volver a el. */
public record SetPanelPayload(BlockPos pos, boolean timed, boolean restsOn, int seconds) implements CustomPacketPayload {
	public static final Type<SetPanelPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "configure_panel"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SetPanelPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, SetPanelPayload::pos, ByteBufCodecs.BOOL, SetPanelPayload::timed, ByteBufCodecs.BOOL, SetPanelPayload::restsOn, ByteBufCodecs.VAR_INT, SetPanelPayload::seconds,
			SetPanelPayload::new);

	@Override
	public Type<SetPanelPayload> type() {
		return TYPE;
	}

	/** El cliente puede enviar cualquier cosa: solo vale si el jugador llega al panel y puede construir. */
	void handle(ServerPlayer player) {
		if (player.mayBuild() && player.level().isLoaded(pos) && player.canInteractWithBlock(pos, 4) && player.level().getBlockState(pos).getBlock() instanceof ForerunnerPanelBlock panel)
			panel.configure(player.level(), pos, timed, restsOn, seconds);
	}
}
