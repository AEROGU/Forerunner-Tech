package net.mcreator.fbab.compat;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.handling.IPayloadHandler;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Mensajes entre el cliente y el servidor. Lo que hace el cliente al recibirlos lo pone el: aqui no se pueden nombrar sus clases. */
public final class Net {
	private static final class Channel<T extends CustomPacketPayload> {
		final CustomPacketPayload.Type<T> type;
		final StreamCodec<? super RegistryFriendlyByteBuf, T> codec;
		boolean toClient;
		@Nullable
		BiConsumer<T, ServerPlayer> onServer;
		Consumer<T> onClient = payload -> {
		};

		Channel(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
			this.type = type;
			this.codec = codec;
		}

		void receive(T payload, IPayloadContext context) {
			if (context.flow().isClientbound()) {
				onClient.accept(payload);
			} else if (onServer != null) {
				onServer.accept(payload, (ServerPlayer) context.player());
			}
		}

		void register(PayloadRegistrar registrar) {
			IPayloadHandler<T> handler = this::receive;
			if (toClient && onServer != null) {
				registrar.playBidirectional(type, codec, handler, handler);
			} else if (toClient) {
				registrar.playToClient(type, codec, handler);
			} else {
				registrar.playToServer(type, codec, handler);
			}
		}
	}

	private static final Map<CustomPacketPayload.Type<?>, Channel<?>> CHANNELS = new LinkedHashMap<>();

	private Net() {
	}

	@SuppressWarnings("unchecked")
	private static <T extends CustomPacketPayload> Channel<T> channel(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
		return (Channel<T>) CHANNELS.computeIfAbsent(type, key -> new Channel<>(type, codec));
	}

	public static <T extends CustomPacketPayload> void toServer(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec, BiConsumer<T, ServerPlayer> handler) {
		channel(type, codec).onServer = handler;
	}

	public static <T extends CustomPacketPayload> void toClient(CustomPacketPayload.Type<T> type, StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
		channel(type, codec).toClient = true;
	}

	/** Lo llama el cliente, cuando ya se han registrado todos. */
	@SuppressWarnings("unchecked")
	public static <T extends CustomPacketPayload> void onClient(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
		((Channel<T>) CHANNELS.get(type)).onClient = handler;
	}

	public static void register(IEventBus bus) {
		bus.addListener((RegisterPayloadHandlersEvent event) -> CHANNELS.values().forEach(channel -> channel.register(event.registrar("1"))));
	}

	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		PacketDistributor.sendToPlayer(player, payload);
	}

	public static void sendAround(ServerLevel level, Vec3 point, double range, CustomPacketPayload payload) {
		PacketDistributor.sendToPlayersNear(level, null, point.x, point.y, point.z, range, payload);
	}
}
