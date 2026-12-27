package net.mcreator.fbab.shield;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.config.ForerunnerConfig;

/**
 * La configuracion del servidor, que es la que vale en una partida. Sin valores, el cliente la pide;
 * con ellos, la cambia. El servidor contesta siempre con la que queda.
 *
 * @param editable en la respuesta, si ese jugador puede cambiarla
 */
public record ConfigPayload(Map<ForerunnerConfig.Value, Integer> values, boolean editable) implements CustomPacketPayload {
	public static final Type<ConfigPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "config"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ConfigPayload> CODEC = StreamCodec.composite(ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT, ForerunnerConfig.Value.values().length), payload -> {
		Map<String, Integer> names = new HashMap<>();
		payload.values.forEach((value, number) -> names.put(value.key(), number));
		return names;
	}, ByteBufCodecs.BOOL, ConfigPayload::editable, (names, editable) -> {
		Map<ForerunnerConfig.Value, Integer> values = new EnumMap<>(ForerunnerConfig.Value.class);
		for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values()) {
			if (!value.isPersonal() && names.get(value.key()) != null)
				values.put(value, names.get(value.key()));
		}
		return new ConfigPayload(values, editable);
	});

	public static ConfigPayload current(boolean editable) {
		Map<ForerunnerConfig.Value, Integer> values = new EnumMap<>(ForerunnerConfig.Value.class);
		for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values()) {
			if (!value.isPersonal())
				values.put(value, ForerunnerConfig.get(value));
		}
		return new ConfigPayload(values, editable);
	}

	@Override
	public Type<ConfigPayload> type() {
		return TYPE;
	}

	void handle(ServerPlayer player) {
		boolean editable = player.level().getServer().isSingleplayerOwner(player.nameAndId()) || player.permissions().hasPermission(Permissions.COMMANDS_ADMIN);
		if (editable && !values.isEmpty()) {
			ForerunnerConfig.set(values);
			ForerunnerBridgesAndBarriersMod.LOGGER.info("{} ha cambiado la configuracion: {}", player.getPlainTextName(), values);
		}
		ServerPlayNetworking.send(player, current(editable));
	}
}
