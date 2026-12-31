package net.mcreator.fbab.dome;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/**
 * Unos domos unidos se estan sobrecalentando para evaporar su agua, o la estan evaporando ya. Mientras se
 * calientan se repite cada segundo, para quien llegue despues.
 *
 * @param age ticks desde que empezaron a calentarse; Dome.HEAT_TICKS es el destello
 */
public record DomeHeatPayload(List<BlockPos> emitters, int age) implements CustomPacketPayload {
	public static final Type<DomeHeatPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "dome_heat"));
	public static final StreamCodec<RegistryFriendlyByteBuf, DomeHeatPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), DomeHeatPayload::emitters, ByteBufCodecs.VAR_INT, DomeHeatPayload::age, DomeHeatPayload::new);

	@Override
	public Type<DomeHeatPayload> type() {
		return TYPE;
	}
}
