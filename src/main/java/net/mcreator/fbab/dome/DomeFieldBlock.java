package net.mcreator.fbab.dome;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Campo de un domo. Da la colision y la luz; la superficie curva la dibuja DomeRenderer. */
public class DomeFieldBlock extends Block implements SimpleWaterloggedBlock {
	public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
	/** Si este hilo esta dibujando algo que no brilla. Lo usan los que construyen los chunks. */
	private static final ThreadLocal<boolean[]> UNLIT = ThreadLocal.withInitial(() -> new boolean[1]);

	public DomeFieldBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(BlockSoundSets.GLASS).strength(-1, 3600000).noLootTable().lightLevel(state -> 12).noOcclusion().pushReaction(PushReaction.IMMOVEABLE).emissiveRendering(state -> !isUnlit()).isRedstoneConductor((state, level, pos) -> false)
				.isValidSpawn((state, level, pos, type) -> false).isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos, box) -> false).randomTicks());
		registerDefaultState(stateDefinition.any().setValue(WATERLOGGED, false));
	}

	/**
	 * Dibuja algo de este bloque con la luz que hay de verdad en su sitio. El juego da el brillo del bloque a todas
	 * sus caras, y el agua que retiene el domo destacaria de noche. Al bloque no se le puede quitar: ilumina el suelo de al lado.
	 */
	public static void drawUnlit(Runnable draw) {
		boolean before = setUnlit(true);
		try {
			draw.run();
		} finally {
			setUnlit(before);
		}
	}

	public static boolean isUnlit() {
		return UNLIT.get()[0];
	}

	/** Cambia si este hilo dibuja sin el brillo del campo, y devuelve como estaba. */
	public static boolean setUnlit(boolean unlit) {
		boolean[] current = UNLIT.get();
		boolean before = current[0];
		current[0] = unlit;
		return before;
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(WATERLOGGED);
	}

	/** Restos de un domo apagado mientras esta parte del mundo no estaba cargada. */
	@Override
	protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		DomeFields.get(level).tidy(level, pos);
	}

	@Override
	public boolean propagatesSkylightDown(BlockState state) {
		return true;
	}

	@Override
	public int getLightDampening(BlockState state) {
		return 0;
	}

	@Override
	public VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return Shapes.empty();
	}

	/** Sin esto oscureceria el suelo a su alrededor, como un bloque opaco. */
	@Override
	protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
		return 1;
	}

	@Override
	public FluidState getFluidState(BlockState state) {
		return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource() : super.getFluidState(state);
	}

	@Override
	public BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side, BlockPos sidePos, BlockState sideState, RandomSource random) {
		if (state.getValue(WATERLOGGED))
			ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
		return super.updateShape(state, level, ticks, pos, side, sidePos, sideState, random);
	}
}
