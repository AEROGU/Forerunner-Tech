package net.mcreator.fbab.shield;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/**
 * Como estan los emisores de una luz danada, para dibujar sus rayos. Se repite cada segundo
 * mientras dura, asi que sirve tambien a quien llega despues, y se olvida solo si deja de llegar.
 *
 * @param stress dano recibido, de 0 a 1; mas de 1 si estan sobrecargados
 */
public record LightStressPayload(List<BlockPos> emitters, float stress) implements CustomPacketPayload {
	public static final Type<LightStressPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "light_stress"));
	public static final StreamCodec<RegistryFriendlyByteBuf, LightStressPayload> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), LightStressPayload::emitters, ByteBufCodecs.FLOAT, LightStressPayload::stress,
			LightStressPayload::new);
	public static final float OVERLOADED = 2;
	/** A partir de que parte del limite esta a punto de caer. */
	public static final float WARNING = 0.65f;

	@Override
	public Type<LightStressPayload> type() {
		return TYPE;
	}
}
