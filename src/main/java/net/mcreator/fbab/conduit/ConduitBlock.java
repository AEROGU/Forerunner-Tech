package net.mcreator.fbab.conduit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.redstone.Orientation;

import net.mcreator.fbab.building.BuildingContent;

/**
 * Cemento Forerunner que conduce la redstone y brilla cuando lleva senal.
 *
 * Todos los bloques pegados forman un solo conductor, que se comporta como un unico punto de
 * polvo de redstone: la senal mas fuerte que entra por cualquiera sale igual por todos, sin
 * perderse por el camino. Entre el cable y el conductor se pierde un nivel, y eso basta para que
 * no se mantengan encendidos el uno al otro cuando se quita la fuente.
 *
 * Su dibujo solo se abre hacia los conductores de al lado; el que esta solo lo lleva abierto por
 * todos. Eso no afecta a la senal.
 *
 * Nunca carga chunks: el conductor acaba donde acaba el mundo cargado. La parte que quedo fuera se
 * pone al dia cuando su chunk vuelve a cargarse.
 */
public class ConduitBlock extends Block {
	public static final IntegerProperty POWER = BlockStateProperties.POWER;
	private static final Direction[] DIRECTIONS = Direction.values();
	/** Por que lados toca a otro conductor. */
	private static final Map<Direction, BooleanProperty> JOINED = PipeBlock.PROPERTY_BY_DIRECTION;

	/** Bloques cuyo conductor ya se ha revisado en este tick, para no recorrerlo una vez por cada uno. */
	private static final Map<Level, Checked> CHECKED = new WeakHashMap<>();

	private record Checked(long time, LongSet blocks) {
	}

	/** Ultimos conductores encendidos que se recorrieron, con el bloque por el que entra su senal. El mas reciente, primero. */
	private static final Map<Level, List<Fed>> FED = new WeakHashMap<>();
	private static final int MAX_FED = 32;

	private record Fed(LongSet blocks, BlockPos source, int power) {
	}

	/** Chunks con conductores que acaban de cargarse, y el tick hasta el que se espera a poder tocarlos. */
	private static final Map<Level, Long2LongMap> READY = new WeakHashMap<>();
	private static final int READY_WAIT = 200;

	public ConduitBlock(BlockBehaviour.Properties properties) {
		// No es conductor en el sentido del juego: si lo fuera, una senal lo cruzaria sin encenderlo.
		super(properties.sound(BlockSoundSets.STONE).strength(3f, BuildingContent.RESISTANCE).requiresCorrectToolForDrops().lightLevel(state -> state.getValue(POWER) > 0 ? 8 : 0).isRedstoneConductor((state, level, pos) -> false));
		BlockState state = stateDefinition.any().setValue(POWER, 0);
		for (BooleanProperty side : JOINED.values())
			state = state.setValue(side, false);
		registerDefaultState(state);
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWER);
		JOINED.values().forEach(builder::add);
	}

	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		return joined(context.getLevel(), context.getClickedPos(), defaultBlockState());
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

	/** Ese bloque con los lados que tocan a otro conductor. Los que no estan cargados se dejan como estaban. */
	private BlockState joined(Level level, BlockPos pos, BlockState state) {
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			if (isLoaded(level, next))
				state = state.setValue(JOINED.get(direction), level.getBlockState(next).is(this));
		}
		return state;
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
			BlockState neighbor = at(level, pos.relative(direction));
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
			setPower(level, pos, state, power);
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
		Fed fed = fed(level, pos);
		return fed != null && fed.power == power && isFeeding(level, fed);
	}

	/** Si la fuente sigue dando su senal. En un chunk sin cargar no ha podido cambiar. */
	private boolean isFeeding(Level level, Fed fed) {
		return !isLoaded(level, fed.source) || level.getBlockState(fed.source).is(this) && input(level, fed.source) == fed.power;
	}

	private static @Nullable Fed fed(Level level, BlockPos pos) {
		for (Fed fed : FED.getOrDefault(level, List.of())) {
			if (fed.blocks.contains(pos.asLong()))
				return fed;
		}
		return null;
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moving) {
		super.affectNeighborsAfterRemoval(state, level, pos, moving);
		if (state.getValue(POWER) == 0)
			return;
		// Puede haberse partido en trozos sin fuente. Se espera un tick por si se quitan muchos a la vez.
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			if (at(level, next).is(this))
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

	/** Un chunk recien cargado: si tiene conductores, se comparan con los de al lado en cuanto acabe el tick. */
	void onChunkReady(ServerLevel level, LevelChunk chunk) {
		for (LevelChunkSection section : chunk.getSections()) {
			if (!section.hasOnlyAir() && section.maybeHas(state -> state.is(this))) {
				READY.computeIfAbsent(level, key -> new Long2LongOpenHashMap()).put(ChunkPos.pack(chunk.getPos().x(), chunk.getPos().z()), level.getGameTime() + READY_WAIT);
				return;
			}
		}
	}

	void onTickEnd(ServerLevel level) {
		Long2LongMap ready = READY.get(level);
		if (ready == null || ready.isEmpty())
			return;
		List<LevelChunk> chunks = new ArrayList<>();
		ready.long2LongEntrySet().removeIf(entry -> {
			LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(entry.getLongKey()), ChunkPos.getZ(entry.getLongKey()));
			if (chunk != null)
				chunks.add(chunk);
			return chunk != null || level.getGameTime() > entry.getLongValue();
		});
		for (LevelChunk chunk : chunks) {
			redraw(level, chunk);
			rejoin(level, chunk);
		}
	}

	/** Pone al dia el dibujo de los conductores de un chunk y de los que los tocan: los de mundos anteriores no traen sus lados. */
	private void redraw(ServerLevel level, LevelChunk chunk) {
		LevelChunkSection[] sections = chunk.getSections();
		for (int index = 0; index < sections.length; index++) {
			LevelChunkSection section = sections[index];
			if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(this)))
				continue;
			int bottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
			for (int i = 0; i < 4096; i++) {
				int x = i & 15, z = i >> 4 & 15, y = i >> 8;
				if (!section.getBlockState(x, y, z).is(this))
					continue;
				BlockPos pos = chunk.getPos().getBlockAt(x, bottom + y, z);
				redraw(level, pos);
				if (x == 0 || x == 15 || z == 0 || z == 15) {
					for (Direction side : Direction.Plane.HORIZONTAL) {
						BlockPos next = pos.relative(side);
						if (at(level, next).is(this))
							redraw(level, next);
					}
				}
			}
		}
	}

	private void redraw(ServerLevel level, BlockPos pos) {
		BlockState state = level.getBlockState(pos), drawn = joined(level, pos, state);
		if (drawn != state)
			level.setBlock(pos, drawn, UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE);
	}

	/** Revisa los conductores del borde que no llevan la misma senal que su continuacion en el chunk de al lado. */
	private void rejoin(ServerLevel level, LevelChunk chunk) {
		LevelChunkSection[] sections = chunk.getSections();
		for (int index = 0; index < sections.length; index++) {
			LevelChunkSection section = sections[index];
			if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(this)))
				continue;
			int bottom = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
			for (Direction side : Direction.Plane.HORIZONTAL) {
				LevelChunk beside = level.getChunkSource().getChunkNow(chunk.getPos().x() + side.getStepX(), chunk.getPos().z() + side.getStepZ());
				if (beside == null)
					continue;
				for (int along = 0; along < 16; along++) {
					int x = side.getStepX() == 0 ? along : side.getStepX() > 0 ? 15 : 0, z = side.getStepZ() == 0 ? along : side.getStepZ() > 0 ? 15 : 0;
					for (int y = 0; y < 16; y++) {
						BlockState state = section.getBlockState(x, y, z);
						if (!state.is(this))
							continue;
						BlockPos pos = chunk.getPos().getBlockAt(x, bottom + y, z);
						BlockState other = beside.getBlockState(pos.relative(side));
						if (other.is(this) && other.getValue(POWER) != state.getValue(POWER))
							update(level, pos);
					}
				}
			}
		}
	}

	private static boolean isLoaded(Level level, BlockPos pos) {
		return !(level instanceof ServerLevel server) || server.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ())) != null;
	}

	/** Lo que hay ahi, o aire si no esta cargado: preguntarselo al mundo cargaria el chunk. */
	private static BlockState at(Level level, BlockPos pos) {
		return isLoaded(level, pos) ? level.getBlockState(pos) : Blocks.AIR.defaultBlockState();
	}

	/** Recalcula la senal de todo el conductor del que forma parte ese bloque, y devuelve sus bloques. */
	private List<BlockPos> update(Level level, BlockPos origin) {
		List<BlockPos> members = new ArrayList<>();
		LongSet seen = new LongOpenHashSet();
		members.add(origin.immutable());
		seen.add(origin.asLong());
		int power = 0;
		BlockPos source = null;
		boolean cut = false;
		for (int i = 0; i < members.size(); i++) {
			BlockPos pos = members.get(i);
			for (Direction direction : DIRECTIONS) {
				BlockPos next = pos.relative(direction);
				cut |= direction.getAxis() != Direction.Axis.Y && !isLoaded(level, next);
				BlockState state = at(level, next);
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
		List<Fed> known = FED.computeIfAbsent(level, key -> new ArrayList<>());
		if (cut) {
			// La senal puede venir de mas alla de lo cargado: se sigue por donde se recordaba que iba.
			for (Fed fed : known) {
				if (fed.power <= power || seen.contains(fed.source.asLong()) || !isFeeding(level, fed))
					continue;
				LongSet path = reachable(level, fed);
				if (!touches(path, members))
					continue;
				power = fed.power;
				source = fed.source;
				seen.addAll(path);
			}
		}
		if (source != null) {
			BlockPos from = source;
			known.removeIf(fed -> fed.source.equals(from));
			known.add(0, new Fed(seen, source, power));
			if (known.size() > MAX_FED)
				known.remove(MAX_FED);
		} else {
			for (BlockPos pos : members) {
				for (Fed fed : known)
					fed.blocks.remove(pos.asLong());
			}
			known.removeIf(fed -> fed.blocks.isEmpty());
		}
		// Primero cambian todos y despues se avisa, para que nadie vea el conductor a medias.
		List<BlockPos> changed = new ArrayList<>();
		for (BlockPos pos : members) {
			BlockState state = level.getBlockState(pos);
			if (state.is(this) && state.getValue(POWER) != power && setPower(level, pos, state, power))
				changed.add(pos);
		}
		for (BlockPos pos : changed)
			notifyOthers(level, pos);
		return members;
	}

	/** Lo que sigue unido a la fuente de ese conductor. Lo que no esta cargado sigue como se recordaba. */
	private LongSet reachable(Level level, Fed fed) {
		LongSet reached = new LongOpenHashSet();
		List<BlockPos> pending = new ArrayList<>();
		pending.add(fed.source);
		reached.add(fed.source.asLong());
		for (int i = 0; i < pending.size(); i++) {
			for (Direction direction : DIRECTIONS) {
				BlockPos next = pending.get(i).relative(direction);
				if (fed.blocks.contains(next.asLong()) && (!isLoaded(level, next) || level.getBlockState(next).is(this)) && reached.add(next.asLong()))
					pending.add(next);
			}
		}
		return reached;
	}

	private static boolean touches(LongSet blocks, List<BlockPos> members) {
		for (BlockPos pos : members) {
			if (blocks.contains(pos.asLong()))
				return true;
		}
		return false;
	}

	/** En el borde de lo cargado no se avisa a los vecinos de que cambio el bloque: el juego cargaria su chunk. */
	private static boolean setPower(Level level, BlockPos pos, BlockState state, int power) {
		boolean edge = false;
		for (Direction direction : Direction.Plane.HORIZONTAL)
			edge |= !isLoaded(level, pos.relative(direction));
		return level.setBlock(pos, state.setValue(POWER, power), edge ? UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE : UPDATE_CLIENTS);
	}

	private void notifyOthers(Level level, BlockPos pos) {
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			if (isLoaded(level, next) && !level.getBlockState(next).is(this))
				level.neighborChanged(next, this, null);
		}
	}

	/** Senal que entra a ese bloque desde fuera del conductor. */
	private int input(Level level, BlockPos pos) {
		int power = 0;
		for (Direction direction : DIRECTIONS) {
			BlockPos next = pos.relative(direction);
			BlockState state = at(level, next);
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
			BlockState source = at(level, behind);
			power = Math.max(power, lessFromWire(source, source.getDirectSignal(level, behind, side)));
		}
		return power;
	}

	private static int lessFromWire(BlockState source, int power) {
		return source.is(Blocks.REDSTONE_WIRE) ? Math.max(0, power - 1) : power;
	}
}
