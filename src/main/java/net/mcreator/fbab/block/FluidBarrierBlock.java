package net.mcreator.fbab.block;

import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.emitter.LightPassage;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;
import net.mcreator.fbab.procedures.FluidBarrierOnUpdateProcedure;

import org.jetbrains.annotations.Nullable;

public class FluidBarrierBlock extends Block {
	public static final DirectionProperty FACING = DirectionalBlock.FACING;
	public static final IntegerProperty LIGHTPOWER = IntegerProperty.create("lightpower", 0, 128);

	public FluidBarrierBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(SoundType.AMETHYST).strength(-1, 3600000).lightLevel(blockstate -> 12).noCollission().forceSolidOn().pushReaction(PushReaction.BLOCK).hasPostProcess((bs, br, bp) -> true).emissiveRendering((bs, br, bp) -> true)); // CUSTOM: forceSolidOn() para que los fluidos no atraviesen ni destruyan la barrera
		this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(LIGHTPOWER, 1).setValue(LightPassage.BEAM, LightPassage.Beam.NONE)); // CUSTOM: BEAM, el haz de energia que cruza la barrera
	}



	@Override
	public boolean skipRendering(BlockState state, BlockState adjacentBlockState, Direction side) {
		return adjacentBlockState.getBlock() == this ? true : super.skipRendering(state, adjacentBlockState, side);
	}

	/** CUSTOM: jugadores y criaturas la atraviesan; los proyectiles no. */
	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
		return context instanceof EntityCollisionContext entity && entity.getEntity() instanceof Projectile ? Shapes.block() : Shapes.empty();
	}

	@Override
	public boolean propagatesSkylightDown(BlockState state, BlockGetter world, BlockPos pos) {
		return true;
	}

	@Override
	public int getLightBlock(BlockState state, BlockGetter world, BlockPos pos) {
		return 0;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		super.createBlockStateDefinition(builder);
		builder.add(FACING, LIGHTPOWER, LightPassage.BEAM);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = super.getStateForPlacement(context);
		if (state == null)
			return null;
		return state.setValue(FACING, context.getNearestLookingDirection().getOpposite()).setValue(LIGHTPOWER, 1);
	}

	public BlockState rotate(BlockState state, Rotation rot) {
		Direction beam = state.getValue(LightPassage.BEAM).direction;
		return state.setValue(FACING, rot.rotate(state.getValue(FACING))).setValue(LightPassage.BEAM, LightPassage.Beam.of(beam == null ? null : rot.rotate(beam)));
	}

	public BlockState mirror(BlockState state, Mirror mirrorIn) {
		return state.rotate(mirrorIn.getRotation(state.getValue(FACING)));
	}


	@Override
	public void onPlace(BlockState blockstate, Level world, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(blockstate, world, pos, oldState, moving);
		LightPassage.Beam beam = LightPassage.beamThrough(oldState);
		if (beam != LightPassage.Beam.NONE && !world.isClientSide()) {
			// CUSTOM: ocupa el sitio de un haz de energia, que la sigue cruzando
			world.setBlock(pos, blockstate.setValue(LightPassage.BEAM, beam), 3);
			return;
		}
		update(blockstate, world, pos);
	}

	/** CUSTOM: la barrera como siempre y, ademas, el haz de energia que la cruza. */
	private void update(BlockState blockstate, Level world, BlockPos pos) {
		BlockState behind = world.getBlockState(pos.relative(blockstate.getValue(FACING).getOpposite()));
		if (!behind.is(this) && !behind.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER_ON) && LightPassage.leaveBeam(world, pos))
			return;
		FluidBarrierOnUpdateProcedure.execute(world, pos.getX(), pos.getY(), pos.getZ(), blockstate);
		LightPassage.update(world, pos);
	}

	@Override
	public void neighborChanged(BlockState blockstate, Level world, BlockPos pos, Block neighborBlock, BlockPos fromPos, boolean moving) {
		super.neighborChanged(blockstate, world, pos, neighborBlock, fromPos, moving);
		update(blockstate, world, pos);
	}
}