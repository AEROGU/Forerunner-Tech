package net.mcreator.fbab.conduit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.redstone.Orientation;

/**
 * Cemento Forerunner que conduce la redstone y brilla cuando lleva senal.
 *
 * Todos los bloques pegados forman un solo conductor, que se comporta como un unico punto de
 * polvo de redstone: la senal mas fuerte que entra por cualquiera sale igual por todos, sin
 * perderse por el camino. Entre el cable y el conductor se pierde un nivel, y eso basta para que
 * no se mantengan encendidos el uno al otro cuando se quita la fuente.
 */
public class ConduitBlock extends Block {
	public static final IntegerProperty POWER = BlockStateProperties.POWER;
	private static final Direction[] DIRECTIONS = Direction.values();

	/** Bloques cuyo conductor ya se ha revisado en este tick, para no recorrerlo una vez por cada uno. */
	private static final Map<Level, Checked> CHECKED = new WeakHashMap<>();

	private record Checked(long time, LongSet blocks) {
	}

	/** Ultimo conductor encendido que se recorrio, con el bloque por el que entra su senal. */
	private static final Map<Level, Fed> FED = new WeakHashMap<>();

	private record Fed(LongSet blocks, BlockPos source, int power) {
	}

	public ConduitBlock(BlockBehaviour.Properties properties) {
		// No es conductor en el sentido del juego: si lo fuera, una senal lo cruzaria sin encenderlo.
		super(properties.sound(BlockSoundSets.STONE).strength(3f, 10f).requiresCorrectToolForDrops().lightLevel(state -> state.getValue(POWER) > 0 ? 8 : 0).isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(POWER, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWER);
	}

	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWER);
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		if (level.isClientSide() || oldState.is(this))
			return;
		int input = input(level, pos), joined = -1;
		for (Direction direction : DIRECTIONS) {
			BlockState neighbor = level.getBlockState(pos.relative(direction));
			if (!neighbor.is(this))
				continue;
			int power = neighbor.getValue(POWER);
			if (joined >= 0 && joined != power || input > power) {
				update(level, pos);
				return;
			}
			joined = power;
		}
		// Caso normal: se suma a lo que ya habia, sin tener que recorrerlo.
		int power = Math.max(joined, input);
		if (power != state.getValue(POWER)) {
			level.setBlock(pos, state.setValue(POWER, power), UPDATE_CLIENTS);
			notifyOthers(level, pos);
		}
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, @Nullable Orientation orientation, boolean moving) {
		super.neighborChanged(state, level, pos, neighbor, orientation, moving);
		// De los cambios del propio conductor se encargan onPlace y affectNeighborsAfterRemoval.
		if (level.isClientSide() || neighbor == this)
			return;
		int input = input(level, pos), power = state.getValue(POWER);
		if (input > power || input < power && !isStillFed(level, pos, power))
			update(level, pos);
	}

	/**
	 * Si la senal entra por otro bloque que ya se conoce y sigue ahi: evita recorrer el conductor
	 * cada vez que cambia algo a su lado. Si se ha partido, lo resuelve tick.
	 */
	private boolean isStillFed(Level level, BlockPos pos, int power) {
		Fed fed = FED.get(level);
		return fed != null && fed.power == power && fed.blocks.contains(pos.asLong()) && level.getBlockState(fed.source).is(this) && input(level, fed.source) == power;
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moving) {
		super.affectNeighborsAfterRemoval(state, level, pos, moving);
		if (state.getValue(POWER) == 0)
			return;
		// Puede haberse partido en trozos sin fuente. Se espera un tick por si se quitan muchos a la vez.
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			if (level.getBlockState(next).is(this))
				level.scheduleTick(next, this, 1);
		}
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		Checked checked = CHECKED.get(level);
		if (checked == null || checked.time != level.getGameTime()) {
			checked = new Checked(level.getGameTime(), new LongOpenHashSet());
			CHECKED.put(level, checked);
		}
		if (!checked.blocks.contains(pos.asLong())) {
			for (BlockPos member : update(level, pos))
				checked.blocks.add(member.asLong());
		}
	}

	/** Recalcula la senal de todo el conductor del que forma parte ese bloque, y devuelve sus bloques. */
	private List<BlockPos> update(Level level, BlockPos origin) {
		List<BlockPos> members = new ArrayList<>();
		LongSet seen = new LongOpenHashSet();
		members.add(origin.immutable());
		seen.add(origin.asLong());
		int power = 0;
		BlockPos source = null;
		for (int i = 0; i < members.size(); i++) {
			BlockPos pos = members.get(i);
			for (Direction direction : DIRECTIONS) {
				BlockPos next = pos.relative(direction);
				BlockState state = level.getBlockState(next);
				if (state.is(this)) {
					if (seen.add(next.asLong()))
						members.add(next);
					continue;
				}
				int input = inputFrom(level, next, state, direction);
				if (input > power) {
					power = input;
					source = pos;
				}
			}
		}
		if (source != null)
			FED.put(level, new Fed(seen, source, power));
		// Primero cambian todos y despues se avisa, para que nadie vea el conductor a medias.
		List<BlockPos> changed = new ArrayList<>();
		for (BlockPos pos : members) {
			BlockState state = level.getBlockState(pos);
			if (state.is(this) && state.getValue(POWER) != power && level.setBlock(pos, state.setValue(POWER, power), UPDATE_CLIENTS))
				changed.add(pos);
		}
		for (BlockPos pos : changed)
			notifyOthers(level, pos);
		return members;
	}

	private void notifyOthers(Level level, BlockPos pos) {
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			if (!level.getBlockState(next).is(this))
				level.neighborChanged(next, this, null);
		}
	}

	/** Senal que entra a ese bloque desde fuera del conductor. */
	private int input(Level level, BlockPos pos) {
		int power = 0;
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			BlockState state = level.getBlockState(next);
			if (!state.is(this))
				power = Math.max(power, inputFrom(level, next, state, direction));
		}
		return power;
	}

	private static int inputFrom(Level level, BlockPos pos, BlockState state, Direction direction) {
		int power = lessFromWire(state, state.getSignal(level, pos, direction));
		if (!state.isRedstoneConductor(level, pos))
			return power;
		// Un bloque solido pasa la senal de lo que lo alimenta, que tambien puede ser cable.
		for (Direction side : DIRECTIONS) {
			BlockPos behind = pos.relative(side);
			BlockState source = level.getBlockState(behind);
			power = Math.max(power, lessFromWire(source, source.getDirectSignal(level, behind, side)));
		}
		return power;
	}

	private static int lessFromWire(BlockState source, int power) {
		return source.is(Blocks.REDSTONE_WIRE) ? Math.max(0, power - 1) : power;
	}
}
