package net.mcreator.fbab.building;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * La luz con el panel orientado. AXIS dice hacia donde se alarga en el suelo y el techo; UPRIGHT, si en las
 * paredes va de pie. El estado inicial se ve igual que la luz sin orientar de los mundos ya guardados.
 */
public class ForerunnerLampBlock extends RedstoneLampBlock {
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final BooleanProperty UPRIGHT = BooleanProperty.create("upright");

	public ForerunnerLampBlock(BlockBehaviour.Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(AXIS, Direction.Axis.X).setValue(UPRIGHT, false));
	}

	/** El panel se alarga desde el bloque en el que se apoya; sobre un suelo o un techo, hacia donde se mira. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		Direction.Axis clicked = context.getClickedFace().getAxis();
		boolean upright = clicked == Direction.Axis.Y;
		return super.getStateForPlacement(context).setValue(UPRIGHT, upright).setValue(AXIS, upright ? context.getHorizontalDirection().getAxis() : clicked);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90 ? state.cycle(AXIS) : state;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(AXIS, UPRIGHT);
	}
}
