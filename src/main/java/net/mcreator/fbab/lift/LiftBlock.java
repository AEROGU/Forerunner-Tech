package net.mcreator.fbab.lift;

import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModSounds;
import net.mcreator.fbab.shield.LightShields;

/** Base del elevador gravitatorio. Se enciende con redstone, como los emisores, y los golpes a la base lo apagan un rato. En el techo cuelga boca abajo. */
public class LiftBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
	/** Con senal y sin sobrecargar: el elevador esta encendido. */
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	/** Colgado de un techo: el haz baja y tira hacia arriba. */
	public static final BooleanProperty HANGING = BlockStateProperties.HANGING;
	/** Lo han derribado a golpes, pero aun tiene senal: no sube a nadie, aunque frena a quien caiga encima. */
	public static final BooleanProperty RESERVE = BooleanProperty.create("reserve");
	/** Bajo el agua la guarda dentro, para que no quede un hueco a su alrededor. */
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	private static final VoxelShape SHAPE = box(0, 0, 0, 16, 4, 16), HANGING_SHAPE = box(0, 12, 0, 16, 16, 16);

	/** Abre la interfaz. Lo asigna el cliente: aqui no se pueden nombrar sus clases. */
	public static Consumer<BlockPos> screenOpener = pos -> {
	};

	public LiftBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(BlockSoundSets.METAL).strength(5f, 10f).requiresCorrectToolForDrops().noOcclusion().lightLevel(state -> state.getValue(POWERED) ? 12 : state.getValue(RESERVE) ? 5 : 0).isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(POWERED, false).setValue(HANGING, false).setValue(RESERVE, false).setValue(WATERLOGGED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWERED, HANGING, RESERVE, WATERLOGGED);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(POWERED, context.getLevel().hasNeighborSignal(context.getClickedPos())).setValue(HANGING, context.getClickedFace() == Direction.DOWN).setValue(WATERLOGGED, context.getLevel().getFluidState(context.getClickedPos()).is(Fluids.WATER));
	}

	@Override
	public FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource() : super.getFluidState(state);
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos sidePos, BlockState sideState, RandomSource random) {
		if (state.getValue(WATERLOGGED))
			ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		return super.updateShape(state, level, ticks, pos, side, sidePos, sideState, random);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return state.getValue(HANGING) ? HANGING_SHAPE : SHAPE;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide())
			screenOpener.accept(pos);
		return InteractionResult.SUCCESS;
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		// Puesto con un comando o una estructura, nadie le ha dicho si ya tiene senal.
		if (!oldState.is(this))
			level.scheduleTick(pos, this, 2);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		checkSignal(state, level, pos);
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, @Nullable Orientation orientation, boolean moving) {
		super.neighborChanged(state, level, pos, neighbor, orientation, moving);
		if (level instanceof ServerLevel server)
			checkSignal(state, server, pos);
	}

	/** Lo enciende o lo apaga segun su senal. Sobrecargado, sigue apagado aunque la tenga. */
	public static void checkSignal(BlockState state, ServerLevel level, BlockPos pos) {
		boolean signal = level.hasNeighborSignal(pos), overloaded = LightShields.get(level).isOverloaded(pos), powered = signal && !overloaded;
		BlockState now = state.setValue(POWERED, powered).setValue(RESERVE, signal && overloaded && !state.getValue(HANGING));
		if (now == state)
			return;
		level.setBlock(pos, now, UPDATE_CLIENTS);
		if (powered != state.getValue(POWERED))
			level.playSound(null, pos, powered ? ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_ACTIVATION : ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_DEACTIVATION, SoundSource.BLOCKS, 1, 1.1f);
	}

	@Override
	protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int data) {
		BlockEntity entity = level.getBlockEntity(pos);
		return entity != null && entity.triggerEvent(id, data);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new LiftBlockEntity(pos, state);
	}

	@Override
	@Nullable
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		// En los dos lados: cada jugador se mueve en su cliente, y las criaturas, en el servidor.
		return type != LiftContent.LIFT_ENTITY ? null : (tickLevel, pos, tickState, entity) -> ((LiftBlockEntity) entity).tick(tickLevel);
	}
}
