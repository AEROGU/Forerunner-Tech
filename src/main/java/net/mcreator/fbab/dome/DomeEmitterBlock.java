package net.mcreator.fbab.dome;


import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModSounds;
import net.mcreator.fbab.shield.LightShields;

/** Emisor de domo: con senal de redstone levanta un campo a su alrededor. El radio se elige con clic derecho. */
public class DomeEmitterBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	/** Bajo el agua la guarda dentro, para que no quede un hueco a su alrededor. {@link DomeDrain} se la quita. */
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	private static final VoxelShape SHAPE = Shapes.or(box(0, 0, 0, 16, 5, 16), box(3, 5, 3, 13, 8, 13), box(5, 8, 5, 11, 14, 11));

	public DomeEmitterBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(SoundType.METAL).strength(5f, 10f).requiresCorrectToolForDrops().noOcclusion().lightLevel(state -> state.getValue(POWERED) ? 12 : 0).isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(POWERED, false).setValue(WATERLOGGED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWERED, WATERLOGGED);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(WATERLOGGED, context.getLevel().getFluidState(context.getClickedPos()).is(Fluids.WATER));
	}

	@Override
	public FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
	}

	@Override
	protected BlockState updateShape(BlockState state, Direction side, BlockState sideState, LevelAccessor level, BlockPos pos, BlockPos sidePos) {
		if (state.getValue(WATERLOGGED))
			level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		return super.updateShape(state, side, sideState, level, pos, sidePos);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (!level.isClientSide() && level.getBlockEntity(pos) instanceof DomeEmitterBlockEntity emitter)
			player.openMenu(emitter);
		return InteractionResult.sidedSuccess(level.isClientSide());
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		if (!oldState.is(this))
			level.scheduleTick(pos, this, 2);
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos neighborPos, boolean moving) {
		super.neighborChanged(state, level, pos, neighbor, neighborPos, moving);
		if (level instanceof ServerLevel server)
			checkSignal(state, server, pos);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		checkSignal(state, level, pos);
	}

	/** Lo enciende o lo apaga segun su senal. Sobrecargado, sigue apagado aunque la tenga. */
	public static void checkSignal(BlockState state, ServerLevel level, BlockPos pos) {
		boolean powered = level.hasNeighborSignal(pos) && !LightShields.get(level).isOverloaded(pos);
		if (powered == state.getValue(POWERED))
			return;
		level.setBlock(pos, state.setValue(POWERED, powered), UPDATE_CLIENTS);
		SoundEvent sound = powered ? ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_ACTIVATION : ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_DEACTIVATION;
		level.playSound(null, pos, sound, SoundSource.BLOCKS, 2, 1);
	}

	@Override
	protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
		if (!state.is(newState.getBlock()) && level instanceof ServerLevel server) {
			if (level.getBlockEntity(pos) instanceof DomeEmitterBlockEntity emitter)
				Containers.dropContents(level, pos, emitter.fuel());
			DomeFields.get(server).remove(server, pos);
		}
		super.onRemove(state, level, pos, newState, moving);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new DomeEmitterBlockEntity(pos, state);
	}

	@Override
	@Nullable
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (level.isClientSide() || type != DomeContent.EMITTER_ENTITY)
			return null;
		return (tickLevel, pos, tickState, entity) -> ((DomeEmitterBlockEntity) entity).serverTick((ServerLevel) tickLevel, tickState);
	}
}
