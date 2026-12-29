package net.mcreator.fbab.building;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Interruptor empotrado en la pared, con un holograma flotando delante. Dos puestos uno encima del otro se
 * unen en un solo panel: comparten el holograma y el estado.
 *
 * El holograma es parte del modelo, sin nada que dibujar ni calcular por fotograma.
 */
public class ForerunnerPanelBlock extends Block {
	public enum Part implements StringRepresentable {
		SINGLE("single"), LOWER("lower"), UPPER("upper");

		private final String name;

		Part(String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return name;
		}

		/** Hacia donde esta su otra mitad. */
		@Nullable
		Direction partner() {
			return this == SINGLE ? null : this == LOWER ? Direction.UP : Direction.DOWN;
		}

		/** La mitad que es quien tiene a la otra en esa direccion. */
		static Part toward(Direction partner) {
			return partner == Direction.UP ? LOWER : UPPER;
		}
	}

	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

	public ForerunnerPanelBlock(BlockBehaviour.Properties properties) {
		// Como el conductor: si dejara pasar senales ajenas, se confundirian con la suya.
		super(properties.isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false).setValue(PART, Part.SINGLE));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, POWERED, PART);
	}

	/** Mira a quien lo pone, y se une al panel suelto que tenga debajo o, si no, encima. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
		for (Direction side : new Direction[] {Direction.DOWN, Direction.UP}) {
			BlockState other = context.getLevel().getBlockState(context.getClickedPos().relative(side));
			if (other.is(this) && other.getValue(PART) == Part.SINGLE && other.getValue(FACING) == state.getValue(FACING))
				return state.setValue(PART, Part.toward(side)).setValue(POWERED, other.getValue(POWERED));
		}
		return state;
	}

	/** Un panel suelto se une al que acaban de poner a su lado; una mitad copia lo que haga la otra, y se suelta si desaparece. */
	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
		if (direction.getAxis() == Direction.Axis.Y) {
			boolean joined = neighbor.is(this) && neighbor.getValue(FACING) == state.getValue(FACING) && neighbor.getValue(PART).partner() == direction.getOpposite();
			Direction partner = state.getValue(PART).partner();
			if (joined && (partner == null || partner == direction))
				return state.setValue(PART, Part.toward(direction)).setValue(POWERED, neighbor.getValue(POWERED));
			if (partner == direction)
				return state.setValue(PART, Part.SINGLE);
		}
		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random);
	}

	/** Solo por delante, donde esta el holograma: por los otros lados se pueden pegar bloques como a cualquier otro. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (hit.getDirection() != state.getValue(FACING))
			return InteractionResult.PASS;
		if (!level.isClientSide()) {
			boolean on = !state.getValue(POWERED);
			// La otra mitad se entera por updateShape.
			level.setBlock(pos, state.setValue(POWERED, on), UPDATE_ALL);
			level.playSound(null, pos, on ? BuildingContent.PANEL_ON : BuildingContent.PANEL_OFF, SoundSource.BLOCKS, 0.6f, 1);
			level.gameEvent(player, on ? GameEvent.BLOCK_ACTIVATE : GameEvent.BLOCK_DEACTIVATE, pos);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWERED) ? 15 : 0;
	}

	/** Como una palanca, alimenta tambien el bloque en el que se apoya: el de detras. */
	@Override
	protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWERED) && direction == state.getValue(FACING) ? 15 : 0;
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		if (!level.isClientSide() && state.getValue(POWERED) != (oldState.is(this) && oldState.getValue(POWERED)))
			notifySignal(state, level, pos);
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moving) {
		super.affectNeighborsAfterRemoval(state, level, pos, moving);
		if (state.getValue(POWERED))
			notifySignal(state, level, pos);
	}

	private void notifySignal(BlockState state, Level level, BlockPos pos) {
		level.updateNeighborsAt(pos, this, null);
		level.updateNeighborsAt(pos.relative(state.getValue(FACING).getOpposite()), this, null);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}
}
