package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** Avisos del cliente, en lugar de los de Fabric. Cada uno se atiende en el orden en que se registro. */
public final class ClientEvents {
	private record Change(Predicate<BlockState> blocks, UnaryOperator<BlockStateModel> model) {
	}

	private static final List<Consumer<LevelSubmitContext>> RENDERS = new ArrayList<>();
	private static final List<Consumer<ClientLevel>> TICKS = new ArrayList<>(), LEVEL_CHANGES = new ArrayList<>();
	private static final List<Consumer<BlockEntity>> BLOCK_ENTITIES = new ArrayList<>();
	private static final List<Change> MODELS = new ArrayList<>();
	private static final List<Runnable> ATTACKS = new ArrayList<>();

	private ClientEvents() {
	}

	/** Lo que se dibuja en cada fotograma. */
	public static void onRender(Consumer<LevelSubmitContext> render) {
		RENDERS.add(render);
	}

	/** Al final de cada tick del mundo, si no esta en pausa. */
	public static void onTick(Consumer<ClientLevel> tick) {
		TICKS.add(tick);
	}

	/** Al entrar en un mundo, al cambiar de dimension y al salir, que da null. */
	public static void onLevelChange(Consumer<ClientLevel> change) {
		LEVEL_CHANGES.add(change);
	}

	/** Al anadirse al mundo una entidad de bloque de este mod. */
	public static void onBlockEntityLoad(Consumer<BlockEntity> action) {
		BLOCK_ENTITIES.add(action);
	}

	public static void onChunkLoad(Consumer<LevelChunk> action) {
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
			if (event.getLevel().isClientSide())
				action.accept(event.getChunk());
		});
	}

	public static void onChunkUnload(Consumer<LevelChunk> action) {
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
			if (event.getLevel().isClientSide())
				action.accept(event.getChunk());
		});
	}

	/** Cambia el modelo de esos bloques, encima de los cambios anteriores. */
	public static void modifyModels(Predicate<BlockState> blocks, UnaryOperator<BlockStateModel> model) {
		MODELS.add(new Change(blocks, model));
	}

	/** Cada clic de ataque, antes de que el juego haga nada con el. */
	public static void onAttack(Runnable action) {
		ATTACKS.add(action);
	}

	/** Lo llama MinecraftMixin. */
	public static void attack() {
		ATTACKS.forEach(Runnable::run);
	}

	/** Lo llaman las entidades de bloque de este mod. */
	public static void loaded(BlockEntity entity) {
		BLOCK_ENTITIES.forEach(action -> action.accept(entity));
	}

	public static void sendToServer(CustomPacketPayload payload) {
		ClientPacketDistributor.sendToServer(payload);
	}

	public static boolean canSend(CustomPacketPayload.Type<?> type) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		return connection != null && connection.hasChannel(type);
	}

	public static void register(IEventBus bus) {
		bus.addListener((ModelEvent.ModifyBakingResult event) -> {
			for (Block block : BuiltInRegistries.BLOCK) {
				if (!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals(ForerunnerBridgesAndBarriersMod.MODID))
					continue;
				for (BlockState state : block.getStateDefinition().getPossibleStates())
					event.getBakingResult().blockStateModels().computeIfPresent(state, (key, model) -> {
						for (Change change : MODELS)
							model = change.blocks.test(state) ? change.model.apply(model) : model;
						return model;
					});
			}
		});
		NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
			if (event.getLevel() instanceof ClientLevel level)
				TICKS.forEach(tick -> tick.accept(level));
		});
		NeoForge.EVENT_BUS.addListener((LevelEvent.Load event) -> {
			if (event.getLevel() instanceof ClientLevel level)
				LEVEL_CHANGES.forEach(change -> change.accept(level));
		});
		NeoForge.EVENT_BUS.addListener((LevelEvent.Unload event) -> {
			if (event.getLevel() instanceof ClientLevel)
				LEVEL_CHANGES.forEach(change -> change.accept(null));
		});
		NeoForge.EVENT_BUS.addListener((SubmitCustomGeometryEvent event) -> {
			if (Minecraft.getInstance().level == null)
				return;
			LevelSubmitContext context = new LevelSubmitContext(event.getLevelRenderState(), event.getPoseStack(), event.getSubmitNodeCollector());
			RENDERS.forEach(render -> render.accept(context));
		});
	}
}
