package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/** Avisos del cliente, con los nombres de los de Fabric. Cada uno se atiende en el orden en que se registro. */
public final class ClientEvents {
	private record Change(Predicate<BlockState> blocks, UnaryOperator<BakedModel> model) {
	}

	private static final List<Consumer<SubmitContext>> RENDERS = new ArrayList<>();
	private static final List<Consumer<ClientLevel>> TICKS = new ArrayList<>(), LEVEL_CHANGES = new ArrayList<>();
	private static final List<Consumer<BlockEntity>> BLOCK_ENTITIES = new ArrayList<>();
	private static final List<Change> MODELS = new ArrayList<>();
	private static final List<Runnable> ATTACKS = new ArrayList<>();
	@Nullable
	private static SubmitContext frame;

	private ClientEvents() {
	}

	/** Lo que se dibuja en cada fotograma. */
	public static void onRender(Consumer<SubmitContext> render) {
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

	/** Cada chunk que llega, con sus entidades de bloque. */
	public static void onChunkLoad(Consumer<List<BlockEntity>> action) {
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
			if (!(event.getLevel() instanceof ClientLevel))
				return;
			ChunkAccess chunk = event.getChunk();
			List<BlockEntity> entities = new ArrayList<>();
			for (BlockPos pos : chunk.getBlockEntitiesPos()) {
				BlockEntity entity = chunk.getBlockEntity(pos);
				if (entity != null)
					entities.add(entity);
			}
			action.accept(entities);
		});
	}

	/** Cada chunk que llega y cada uno que se va. */
	public static void onChunk(Consumer<LevelChunk> load, Consumer<ChunkPos> unload) {
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
			if (event.getLevel() instanceof ClientLevel && event.getChunk() instanceof LevelChunk chunk)
				load.accept(chunk);
		});
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
			if (event.getLevel() instanceof ClientLevel)
				unload.accept(event.getChunk().getPos());
		});
	}

	/** Cambia el modelo de esos bloques, encima de los cambios anteriores. */
	public static void modifyModels(Predicate<BlockState> blocks, UnaryOperator<BakedModel> model) {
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
		PacketDistributor.sendToServer(payload);
	}

	public static boolean canSend(CustomPacketPayload.Type<?> type) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		return connection != null && connection.hasChannel(type);
	}

	public static void register(IEventBus bus) {
		bus.addListener((ModelEvent.ModifyBakingResult event) -> {
			LayeredModel.clear();
			forEachBlock((id, block) -> {
				for (BlockState state : block.getStateDefinition().getPossibleStates())
					event.getModels().computeIfPresent(BlockModelShaper.stateToModelLocation(state), (key, baked) -> {
						BakedModel model = new LayeredModel(baked);
						for (Change change : MODELS)
							model = change.blocks.test(state) ? change.model.apply(model) : model;
						return model;
					});
			});
			for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
				if (id.getNamespace().equals(ForerunnerBridgesAndBarriersMod.MODID))
					event.getModels().computeIfPresent(ModelResourceLocation.inventory(id), (key, baked) -> new LayeredModel(baked));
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
		NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
			if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES && Minecraft.getInstance().level != null) {
				frame = new SubmitContext(event.getCamera().getPosition(), event.getPartialTick().getGameTimeDeltaPartialTick(false));
				RENDERS.forEach(render -> render.accept(frame));
				frame.drawBefore();
			} else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS && frame != null) {
				frame.drawAfter();
				frame = null;
			}
		});
	}

	private static void forEachBlock(BiConsumer<ResourceLocation, Block> action) {
		for (Block block : BuiltInRegistries.BLOCK) {
			ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
			if (id.getNamespace().equals(ForerunnerBridgesAndBarriersMod.MODID))
				action.accept(id, block);
		}
	}
}
