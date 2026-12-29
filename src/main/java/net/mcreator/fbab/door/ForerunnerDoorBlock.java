package net.mcreator.fbab.door;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Puerta de tres bloques de ancho y cuatro de alto o, si no cabe, tres, con dos hojas que se esconden en el
 * marco. Cada bloque sabe que parte es, y todos cambian a la vez. Se abre mientras cualquiera de ellos
 * reciba redstone.
 *
 * Izquierda y derecha son las de quien la mira de frente.
 */
public class ForerunnerDoorBlock extends Block implements EntityBlock {
	public static final int COLUMNS = 3, ROWS = 4, SHORT_ROWS = 3;
	/** Lo que tardan las hojas en abrirse o cerrarse. */
	public static final int TICKS = 10;

	public static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final IntegerProperty COLUMN = IntegerProperty.create("column", 0, COLUMNS - 1), ROW = IntegerProperty.create("row", 0, ROWS - 1);
	/** De cuatro bloques de alto, y no de tres. */
	public static final BooleanProperty TALL = BooleanProperty.create("tall");
	public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
	/** Las hojas estan en camino hacia donde diga OPEN. */
	public static final BooleanProperty MOVING = BooleanProperty.create("moving");

	/** El marco, en dieciseisavos desde la esquina inferior izquierda: x0, y0, x1, y1. A los lados deja sitio para que un mob camine por el centro de cada bloque. */
	private static final double[][] FRAME = {{0, 0, 3, 44}, {45, 0, 48, 44}, {0, 44, 6, 49}, {42, 44, 48, 49}, {0, 49, 9, 54.4}, {39, 49, 48, 54.4}, {0, 54.4, 48, 64}};
	private static final double[][] SHORT_FRAME = {{0, 0, 3, 29}, {45, 0, 48, 29}, {0, 29, 6, 33}, {42, 29, 48, 33}, {0, 33, 9, 38.4}, {39, 33, 48, 38.4}, {0, 38.4, 48, 48}};
	/** Hasta donde se puede caminar: por encima estorba el marco. */
	private static final int WALKABLE_ROWS = 3;
	private static final VoxelShape[] SHAPES = new VoxelShape[4 * COLUMNS * ROWS * 4];

	public ForerunnerDoorBlock(BlockBehaviour.Properties properties) {
		super(properties.noOcclusion().pushReaction(PushReaction.IMMOVEABLE).isRedstoneConductor((state, level, pos) -> false).isSuffocating((state, level, pos) -> false).isValidSpawn((state, level, pos, type) -> false));
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(COLUMN, 1).setValue(ROW, 0).setValue(TALL, true).setValue(OPEN, false).setValue(MOVING, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, COLUMN, ROW, TALL, OPEN, MOVING);
	}

	public static int rows(BlockState state) {
		return state.getValue(TALL) ? ROWS : SHORT_ROWS;
	}

	/** Hacia donde queda la derecha de quien la mira de frente. */
	public static Direction right(Direction facing) {
		return facing.getCounterClockWise();
	}

	/** El bloque de abajo en el centro, que hace de base. */
	public static BlockPos base(BlockState state, BlockPos pos) {
		return pos.relative(right(state.getValue(FACING)), 1 - state.getValue(COLUMN)).below(state.getValue(ROW));
	}

	private static BlockPos cell(BlockPos base, Direction facing, int column, int row) {
		return base.relative(right(facing), column - 1).above(row);
	}

	private static boolean isBase(BlockState state) {
		return state.getValue(COLUMN) == 1 && state.getValue(ROW) == 0;
	}

	/** Mientras se mueven, sigue tapando o dejando pasar igual que antes de empezar. */
	public static boolean isPassable(BlockState state) {
		return state.getValue(OPEN) != state.getValue(MOVING);
	}

	/** La mas alta que quepa. El bloque en el que se hace clic es el centro de abajo; si asi no cabe, se prueba con las demas partes. */
	@Override
	@Nullable
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		for (boolean tall : new boolean[] {true, false}) {
			BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()).setValue(TALL, tall);
			for (int row = 0; row < rows(state); row++)
				for (int column : new int[] {1, 0, 2}) {
					BlockState part = state.setValue(COLUMN, column).setValue(ROW, row);
					if (fits(context, part, base(part, context.getClickedPos())))
						return part;
				}
		}
		return null;
	}

	private static boolean fits(BlockPlaceContext context, BlockState state, BlockPos base) {
		Level level = context.getLevel();
		for (int column = 0; column < COLUMNS; column++)
			for (int row = 0; row < rows(state); row++) {
				BlockPos pos = cell(base, state.getValue(FACING), column, row);
				BlockState part = state.setValue(COLUMN, column).setValue(ROW, row);
				if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.getBlockState(pos).canBeReplaced(context) || !level.isUnobstructed(part, pos, CollisionContext.empty()))
					return false;
			}
		return true;
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (level.isClientSide())
			return;
		BlockPos base = base(state, pos);
		// Primero todas las partes y despues los avisos: si faltara alguna, las otras se quitarian.
		forEachPart(level, base, state, false, part -> true, (at, part) -> level.setBlock(at, part, UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE));
		forEachPart(level, base, state, true, part -> true, (at, part) -> level.updateNeighborsAt(at, this, null));
		update(level, base, state);
	}

	private interface PartAction {
		void accept(BlockPos pos, BlockState state);
	}

	/** Recorre las partes que ya estan puestas o, si no, como deberian quedar. */
	private void forEachPart(Level level, BlockPos base, BlockState door, boolean placed, Predicate<BlockState> filter, PartAction action) {
		for (int column = 0; column < COLUMNS; column++)
			for (int row = 0; row < rows(door); row++) {
				BlockPos pos = cell(base, door.getValue(FACING), column, row);
				BlockState now = level.getBlockState(pos), part = defaultBlockState().setValue(FACING, door.getValue(FACING)).setValue(TALL, door.getValue(TALL)).setValue(COLUMN, column).setValue(ROW, row);
				if (placed ? isPart(now, door, column, row) : !now.is(this))
					if (filter.test(placed ? now : part))
						action.accept(pos, placed ? now : part);
			}
	}

	/** Si es esa parte de una puerta puesta igual que door. */
	private boolean isPart(BlockState state, BlockState door, int column, int row) {
		return state.is(this) && state.getValue(FACING) == door.getValue(FACING) && state.getValue(TALL) == door.getValue(TALL) && state.getValue(COLUMN) == column && state.getValue(ROW) == row;
	}

	/** Si falta el bloque de al lado que tambien era de la puerta, esta parte se va con el. */
	@Override
	protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
		Direction facing = state.getValue(FACING);
		int column = state.getValue(COLUMN) + (direction == right(facing) ? 1 : direction == right(facing).getOpposite() ? -1 : 0), row = state.getValue(ROW) + direction.getStepY();
		boolean ours = direction.getAxis() != facing.getAxis() && column >= 0 && column < COLUMNS && row >= 0 && row < rows(state);
		return ours && !isPart(neighbor, state, column, row) ? Blocks.AIR.defaultBlockState() : super.updateShape(state, level, ticks, pos, direction, neighborPos, neighbor, random);
	}

	/** Solo la base suelta el objeto. En creativo, o sin pico, se quita antes para que no lo suelte. */
	@Override
	public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
		if (!level.isClientSide() && !isBase(state) && (player.preventsBlockDrops() || !player.hasCorrectToolForDrops(state))) {
			BlockPos base = base(state, pos);
			if (isPart(level.getBlockState(base), state, 1, 0))
				level.setBlock(base, Blocks.AIR.defaultBlockState(), UPDATE_ALL | UPDATE_SUPPRESS_DROPS);
		}
		return super.playerWillDestroy(level, pos, state, player);
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean moving) {
		super.neighborChanged(state, level, pos, block, orientation, moving);
		if (!level.isClientSide())
			update(level, base(state, pos), state);
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		// Puesta con un comando o una estructura, nadie le ha dicho si ya tiene senal.
		if (!level.isClientSide() && !oldState.is(this) && isBase(state))
			level.scheduleTick(pos, this, 2);
	}

	/** Las hojas han llegado. Si mientras tanto cambio la senal, vuelven. */
	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!isBase(state))
			return;
		forEachPart(level, pos, state, true, part -> part.getValue(MOVING), (at, part) -> level.setBlock(at, part.setValue(MOVING, false), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE));
		update(level, pos, state);
	}

	private void update(Level level, BlockPos base, BlockState door) {
		BlockState state = level.getBlockState(base);
		if (!isPart(state, door, 1, 0) || state.getValue(MOVING))
			return;
		boolean open = isPowered(level, base, door);
		if (open == state.getValue(OPEN))
			return;
		forEachPart(level, base, door, true, part -> true, (at, part) -> level.setBlock(at, part.setValue(OPEN, open).setValue(MOVING, true), UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE));
		level.scheduleTick(base, this, TICKS);
		level.playSound(null, base.above(), open ? DoorContent.OPEN : DoorContent.CLOSE, SoundSource.BLOCKS, 1, 1);
		level.gameEvent(null, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, base);
	}

	private boolean isPowered(Level level, BlockPos base, BlockState door) {
		List<BlockPos> powered = new ArrayList<>(1);
		forEachPart(level, base, door, true, part -> powered.isEmpty(), (at, part) -> {
			if (level.hasNeighborSignal(at))
				powered.add(at);
		});
		return !powered.isEmpty();
	}

	/** Abierta es un paso libre y cerrada una pared, tambien para los mobs que buscan camino. */
	@Override
	protected boolean isPathfindable(BlockState state, PathComputationType type) {
		return isPassable(state) && state.getValue(ROW) < WALKABLE_ROWS;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		int index = ((state.getValue(FACING).get2DDataValue() * COLUMNS + state.getValue(COLUMN)) * ROWS + state.getValue(ROW)) * 4 + (isPassable(state) ? 1 : 0) + (state.getValue(TALL) ? 2 : 0);
		VoxelShape shape = SHAPES[index];
		if (shape == null)
			SHAPES[index] = shape = shape(state);
		return shape;
	}

	/** Los mobs anchos, como el devastador, caminan pegados a un lado del hueco, y los altos rozan el dintel de la puerta baja: para ellos el marco no estorba. */
	@Override
	protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		boolean mob = context instanceof EntityCollisionContext entity && entity.getEntity() instanceof Mob;
		return mob && isPassable(state) && state.getValue(ROW) < WALKABLE_ROWS ? Shapes.empty() : super.getCollisionShape(state, level, pos, context);
	}

	private static VoxelShape shape(BlockState state) {
		int left = state.getValue(COLUMN) * 16, bottom = state.getValue(ROW) * 16;
		VoxelShape shape = isPassable(state) ? Shapes.empty() : box(state, 0, 0, 4, 16, 16, 12);
		for (double[] part : state.getValue(TALL) ? FRAME : SHORT_FRAME) {
			double x0 = Math.max(0, part[0] - left), y0 = Math.max(0, part[1] - bottom), x1 = Math.min(16, part[2] - left), y1 = Math.min(16, part[3] - bottom);
			if (x0 < x1 && y0 < y1)
				shape = Shapes.or(shape, box(state, x0, y0, 0, x1, y1, 16));
		}
		return shape.optimize();
	}

	/** De izquierda a derecha y de delante a atras, tal como se ve de frente. */
	private static VoxelShape box(BlockState state, double x0, double y0, double z0, double x1, double y1, double z1) {
		return switch (state.getValue(FACING)) {
			case SOUTH -> Block.box(x0, y0, 16 - z1, x1, y1, 16 - z0);
			case EAST -> Block.box(16 - z1, y0, 16 - x1, 16 - z0, y1, 16 - x0);
			case WEST -> Block.box(z0, y0, x0, z1, y1, x1);
			default -> Block.box(16 - x1, y0, z0, 16 - x0, y1, z1);
		};
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	/** Un espejo tambien cambia la izquierda por la derecha. */
	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return mirror == Mirror.NONE ? state : state.rotate(mirror.getRotation(state.getValue(FACING))).setValue(COLUMN, COLUMNS - 1 - state.getValue(COLUMN));
	}

	@Override
	@Nullable
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return isBase(state) ? new ForerunnerDoorBlockEntity(pos, state) : null;
	}
}
