package net.mcreator.fbab.building;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Vidrio oscuro para suelos y ventanas. El marco solo rodea al conjunto: entre dos vidrios juntos no se dibuja. */
public class ForerunnerGlassBlock extends TransparentBlock {
	/** Por que lados toca a otro vidrio igual. */
	private static final Map<Direction, BooleanProperty> JOINED = PipeBlock.PROPERTY_BY_DIRECTION;

	public ForerunnerGlassBlock(BlockBehaviour.Properties properties) {
		super(properties);
		BlockState state = stateDefinition.any();
		for (BooleanProperty side : JOINED.values())
			state = state.setValue(side, false);
		registerDefaultState(state);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		JOINED.values().forEach(builder::add);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = defaultBlockState();
		for (Direction direction : Direction.values())
			state = state.setValue(JOINED.get(direction), context.getLevel().getBlockState(context.getClickedPos().relative(direction)).is(this));
		return state;
	}

	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
		return super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random).setValue(JOINED.get(direction), neighbor.is(this));
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		BlockState turned = state;
		for (Direction direction : Direction.Plane.HORIZONTAL)
			turned = turned.setValue(JOINED.get(rotation.rotate(direction)), state.getValue(JOINED.get(direction)));
		return turned;
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		BlockState turned = state;
		for (Direction direction : Direction.Plane.HORIZONTAL)
			turned = turned.setValue(JOINED.get(mirror.mirror(direction)), state.getValue(JOINED.get(direction)));
		return turned;
	}
}
