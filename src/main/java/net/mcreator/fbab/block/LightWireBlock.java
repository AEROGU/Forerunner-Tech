package net.mcreator.fbab.block;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.BlockItem;
import net.minecraft.util.RandomSource;
import net.minecraft.network.chat.Component;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.procedures.LightWireOnUpdateProcedure;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import net.mcreator.fbab.dome.DomeFields;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

import java.util.function.Function;
import java.util.function.Consumer;

public class LightWireBlock extends Block implements SimpleWaterloggedBlock {
	public static final EnumProperty<Direction> FACING = DirectionalBlock.FACING;
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	public static final IntegerProperty LIGHTPOWER = IntegerProperty.create("lightpower", 0, 128);
	/** CUSTOM: si cruza el campo de un domo o de un tunel. Entonces es tan solido como el campo, pero la energia sigue pasando. */
	public static final BooleanProperty CROSSING = BooleanProperty.create("crossing");
	private final Function<BlockState, VoxelShape> shapes = this.makeShapes();

	public LightWireBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(BlockSoundSets.AMETHYST_CLUSTER).strength(1000f, 10f).lightLevel(blockstate -> 15).noCollision().pushReaction(PushReaction.POPPED).postProcess((bs, br, bp) -> bp).emissiveRendering(bs -> true)
				.isRedstoneConductor((bs, br, bp) -> false).isValidSpawn((bs, br, bp, type) -> false).isSuffocating((bs, br, bp) -> false).isViewBlocking((bs, br, bp, box) -> false).replaceable());
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIGHTPOWER, 1).setValue(WATERLOGGED, false).setValue(CROSSING, false));
	}

	private Function<BlockState, VoxelShape> makeShapes() {
		return this.getShapeForEachState(state -> {
			return switch (state.getValue(FACING)) {
				case NORTH -> box(6, 6, 0, 10, 10, 16);
				case EAST -> box(0, 6, 6, 16, 10, 10);
				case WEST -> box(0, 6, 6, 16, 10, 10);
				case UP -> box(6, 0, 6, 10, 16, 10);
				case DOWN -> box(6, 0, 6, 10, 16, 10);
				default -> box(6, 6, 0, 10, 10, 16);
			};
		}, WATERLOGGED, LIGHTPOWER, CROSSING);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return crossesField(state) ? Shapes.block() : shapes.apply(state);
	}

	/** CUSTOM: de aqui en adelante, lo que cambia en el sitio por el que cruza un campo. */
	public static boolean crossesField(BlockState state) {
		return state.getBlock() instanceof LightWireBlock && state.getValue(CROSSING);
	}

	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return crossesField(state) ? Shapes.block() : Shapes.empty();
	}

	@Override
	protected VoxelShape getOcclusionShape(BlockState state) {
		return shapes.apply(state);
	}

	@Override
	protected float getShadeBrightness(BlockState state, BlockGetter world, BlockPos pos) {
		return 1;
	}

	@Override
	protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
		return !crossesField(state) && super.canBeReplaced(state, context);
	}

	@Override
	protected boolean canBeReplaced(BlockState state, Fluid fluid) {
		return !crossesField(state) && super.canBeReplaced(state, fluid);
	}

	@Override
	protected float getDestroyProgress(BlockState state, Player player, BlockGetter world, BlockPos pos) {
		return crossesField(state) ? 0 : super.getDestroyProgress(state, player, world, pos);
	}

	/** Al apagarse el haz, el campo ocupa enseguida su sitio. */
	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moving) {
		super.affectNeighborsAfterRemoval(state, level, pos, moving);
		if (crossesField(state))
			DomeFields.get(level).recheck(pos);
	}

	/** Restos de un campo apagado mientras esta parte del mundo no estaba cargada. */
	@Override
	protected boolean isRandomlyTicking(BlockState state) {
		return crossesField(state);
	}

	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		DomeFields.get(level).tidy(level, pos);
	}

	@Override
	public boolean skipRendering(BlockState state, BlockState adjacentBlockState, Direction side) {
		return adjacentBlockState.getBlock() == this ? true : super.skipRendering(state, adjacentBlockState, side);
	}

	@Override
	public boolean propagatesSkylightDown(BlockState state) {
		return state.getFluidState().isEmpty();
	}

	@Override
	public int getLightDampening(BlockState state) {
		return propagatesSkylightDown(state) ? 0 : 1;
	}

	@Override
	public VoxelShape getVisualShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(FACING, LIGHTPOWER, WATERLOGGED, CROSSING);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		if (state == null)
			return null;
		boolean flag = context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER;
		return state.setValue(FACING, context.getNearestLookingDirection().getOpposite()).setValue(LIGHTPOWER, 1).setValue(WATERLOGGED, flag);
	}

	public BlockState rotate(BlockState state, Rotation rot) {
		return state.setValue(FACING, rot.rotate(state.getValue(FACING)));
	}

	public BlockState mirror(BlockState state, Mirror mirrorIn) {
		return state.rotate(mirrorIn.getRotation(state.getValue(FACING)));
	}

	@Override
	public FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource() : super.getFluidState(state);
	}

	@Override
	public BlockState updateShape(BlockState state, LevelReader world, ScheduledTickAccess scheduledTickAccess, BlockPos currentPos, Direction facing, BlockPos facingPos, BlockState facingState, RandomSource random) {
		if (state.getValue(WATERLOGGED)) {
			scheduledTickAccess.scheduleTick(currentPos, Fluids.WATER, Fluids.WATER.getTickDelay(world));
		}
		return super.updateShape(state, world, scheduledTickAccess, currentPos, facing, facingPos, facingState, random);
	}

	@Override
	public ItemStack getCloneItemStack(LevelReader world, BlockPos pos, BlockState state, boolean includeData) {
		return new ItemStack(ForerunnerBridgesAndBarriersModBlocks.POWER_RECEIVER);
	}

	@Override
	public void onPlace(BlockState blockstate, Level world, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(blockstate, world, pos, oldState, moving);
		if (world instanceof ServerLevel level && !crossesField(blockstate) && DomeContent.isField(oldState) && DomeFields.get(level).holds(pos)) {
			// CUSTOM: entra en un campo, que ahi sigue parando a los demas
			world.setBlock(pos, blockstate.setValue(CROSSING, true), 3);
			return;
		}
		LightWireOnUpdateProcedure.execute(world, pos.getX(), pos.getY(), pos.getZ(), blockstate);
	}

	@Override
	public void neighborChanged(BlockState blockstate, Level world, BlockPos pos, Block neighborBlock, @Nullable Orientation orientation, boolean moving) {
		super.neighborChanged(blockstate, world, pos, neighborBlock, orientation, moving);
		LightWireOnUpdateProcedure.execute(world, pos.getX(), pos.getY(), pos.getZ(), blockstate);
	}

	public static class Item extends BlockItem {
		public Item(Item.Properties properties) {
			super(ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE, properties);
		}

		@Override
		public void appendHoverText(ItemStack itemstack, Item.TooltipContext context, TooltipDisplay tooltipDisplay, Consumer<Component> componentConsumer, TooltipFlag flag) {
			super.appendHoverText(itemstack, context, tooltipDisplay, componentConsumer, flag);
			componentConsumer.accept(Component.translatable("block.forerunner_bridges_and_barriers.light_wire.description_0"));
		}
	}
}