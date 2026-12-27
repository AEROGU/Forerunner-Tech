package net.mcreator.fbab.lift;

import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Base del elevador gravitatorio. Funciona siempre, como los de Halo; una senal de redstone lo apaga. */
public class LiftBlock extends Block implements EntityBlock {
	/** Con senal: el elevador esta apagado. */
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	private static final VoxelShape SHAPE = box(0, 0, 0, 16, 4, 16);

	/** Abre la interfaz. Lo asigna el cliente: aqui no se pueden nombrar sus clases. */
	public static Consumer<BlockPos> screenOpener = pos -> {
	};

	public LiftBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(BlockSoundSets.METAL).strength(5f, 10f).requiresCorrectToolForDrops().noOcclusion().lightLevel(state -> state.getValue(POWERED) ? 0 : 12).isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(POWERED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWERED);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return defaultBlockState().setValue(POWERED, context.getLevel().hasNeighborSignal(context.getClickedPos()));
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide())
			screenOpener.accept(pos);
		return InteractionResult.SUCCESS;
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, @Nullable Orientation orientation, boolean moving) {
		super.neighborChanged(state, level, pos, neighbor, orientation, moving);
		boolean powered = level.hasNeighborSignal(pos);
		if (!level.isClientSide() && powered != state.getValue(POWERED))
			level.setBlock(pos, state.setValue(POWERED, powered), UPDATE_CLIENTS);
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
