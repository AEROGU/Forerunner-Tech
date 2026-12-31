package net.mcreator.fbab.shield;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** El jugador ha golpeado una luz con lo que lleva en la mano. */
public record StrikeLightPayload(BlockHitResult hit) implements CustomPacketPayload {
	public static final Type<StrikeLightPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "strike_light"));
	public static final StreamCodec<RegistryFriendlyByteBuf, StrikeLightPayload> CODEC = StreamCodec.of((buffer, payload) -> buffer.writeBlockHitResult(payload.hit), buffer -> new StrikeLightPayload(buffer.readBlockHitResult()));

	@Override
	public Type<StrikeLightPayload> type() {
		return TYPE;
	}

	/** El cliente puede enviar cualquier cosa: solo vale si el jugador llega a esa luz, y con la fuerza que tenga ya cargada. */
	void handle(ServerPlayer player) {
		BlockPos pos = hit.getBlockPos();
		if (player.isSpectator() || !player.isAlive() || !player.level().isLoaded(pos) || !player.canInteractWithBlock(pos, 1) || !(hit.getLocation().distanceToSqr(Vec3.atCenterOf(pos)) < 4))
			return;
		float ready = player.getAttackStrengthScale(0.5f);
		LightShields.get(player.serverLevel()).hit(player.serverLevel(), hit, (float) player.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2f + ready * ready * 0.8f));
		player.resetAttackStrengthTicker();
	}
}
