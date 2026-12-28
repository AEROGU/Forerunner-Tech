package net.mcreator.fbab.dome;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.mcreator.fbab.procedures.IsEmittedBlockProcedure;

/**
 * El tunel en el que esta un emisor de domo, si es que esta en uno.
 *
 * Dentro de un tunel no se forma la cupula: el campo lo cierra por cada lado, con una pared recta, y
 * no sale fuera. Se recorre desde el emisor, siguiendo las curvas y las ramas, hasta tantos bloques
 * como mida el radio o hasta donde se abre, y ahi se busca un corte que quede entero entre paredes.
 *
 * Una casa no es un tunel: es casi tan ancha como larga, o sus puertas son mucho mas pequenas que ella.
 *
 * Lo calculan igual el servidor y el cliente. Solo hay que repetirlo si cambia el terreno.
 */
public final class DomeTunnel {
	/** Lo mas ancho y alto que puede ser un corte, y las posiciones que puede tener. */
	private static final int MAX_SPAN = 9, MAX_SECTION = 64;
	/** Altura maxima del techo sobre el emisor. */
	private static final int MAX_CEILING = 8;
	/** Bloques que se recorren, como poco, para decidir si es un tunel, aunque el radio sea menor. */
	private static final int PROBE = 16;
	private static final int MAX_CELLS = 5000, MAX_CAPS = 24;
	/** Posiciones de un cruce de tuneles: en medio no hay paredes cerca, pero tampoco es el exterior. */
	private static final int MAX_POCKET = 128;
	/** Veces que debe ser mas largo que ancho, y parte de su corte que debe tener abierta algun lado. */
	private static final double MIN_LENGTH = 2.5, MIN_OPENING = 0.5;
	/** Un cierre no va pegado al emisor. */
	private static final int MIN_DISTANCE = 2;
	/** Bloques por tick a los que corre la energia por el techo. */
	public static final float STREAM_SPEED = 1.2f;

	private static final byte WALL = 0, OPEN = 1, UNLOADED = 2;
	private static final long NONE = Long.MIN_VALUE;
	private static final Direction.Axis[] AXES = Direction.Axis.values();

	/**
	 * Un cierre: una pared recta de campo.
	 *
	 * @param out      hacia donde queda el exterior
	 * @param distance bloques desde el emisor, siguiendo el tunel
	 */
	public record Cap(LongList cells, Direction out, int distance) {
	}

	private final BlockPos center;
	private final int radius;
	private final long time;
	private final boolean valid;
	private boolean incomplete;
	/** Bloques libres que hay sobre el emisor. */
	private int ceiling;
	/** Distancia al emisor, siguiendo el tunel, de cada posicion de dentro, incluidos los cierres. */
	private final Long2IntOpenHashMap inside = new Long2IntOpenHashMap();
	private final Long2LongOpenHashMap parents = new Long2LongOpenHashMap();
	private final LongOpenHashSet capCells = new LongOpenHashSet();
	private List<Cap> caps = new ArrayList<>();
	/** Lo que se ha mirado: si algo de esto cambia, hay que repetirlo. */
	private final Long2ByteOpenHashMap terrain = new Long2ByteOpenHashMap();
	private final Long2ByteOpenHashMap exposed = new Long2ByteOpenHashMap();
	private long[] watched;
	private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

	public DomeTunnel(Level level, BlockPos center, int radius) {
		this.center = center.immutable();
		this.radius = radius;
		time = level.getGameTime();
		inside.defaultReturnValue(-1);
		parents.defaultReturnValue(NONE);
		terrain.defaultReturnValue((byte) -1);
		exposed.defaultReturnValue((byte) -1);
		valid = find(level);
		watched = terrain.keySet().toLongArray();
	}

	public BlockPos center() {
		return center;
	}

	public int radius() {
		return radius;
	}

	/** Si el emisor esta en un tunel. */
	public boolean isValid() {
		return valid;
	}

	/** Si al calcularlo faltaba por cargar algo de alrededor. */
	public boolean isIncomplete() {
		return incomplete;
	}

	public int ceiling() {
		return ceiling;
	}

	public List<Cap> caps() {
		return caps;
	}

	/** La posicion anterior a esa en el camino desde el emisor, o esa misma si es la primera. */
	public long towardsCenter(long cell) {
		long parent = parents.get(cell);
		return parent == NONE ? cell : parent;
	}

	public Long2IntMap inside() {
		return inside;
	}

	/** Si esa posicion es del tunel y no de un cierre. */
	public boolean isInterior(long cell) {
		return inside.containsKey(cell) && !capCells.contains(cell);
	}

	/** Si dos tuneles son partes del mismo. */
	public boolean overlaps(DomeTunnel other) {
		if (center.distManhattan(other.center) > 3 * (radius + other.radius))
			return false;
		Long2IntMap less = inside.size() < other.inside.size() ? inside : other.inside;
		DomeTunnel more = less == inside ? other : this, own = less == inside ? this : other;
		for (long cell : less.keySet()) {
			if (own.isInterior(cell) && more.isInterior(cell))
				return true;
		}
		return false;
	}

	/** Ticks que tarda el haz en llegar al techo. */
	public int beamTicks() {
		return 3 + ceiling / 2;
	}

	/** Ticks que tarda la energia en llegar a un cierre. */
	public int arrival(Cap cap) {
		return beamTicks() + Math.round((cap.distance + ceiling) / STREAM_SPEED);
	}

	/** Ticks que tarda en cerrarse entero. */
	public int formTicks() {
		int most = 0;
		for (Cap cap : caps)
			most = Math.max(most, arrival(cap));
		return most + 1;
	}

	public long age(Level level) {
		return level.getGameTime() - time;
	}

	/** Si ha cambiado el terreno en alguna de esas posiciones, contadas desde una y dando la vuelta. */
	public boolean isStale(Level level, long from, int count) {
		for (int i = 0; i < Math.min(count, watched.length); i++) {
			long cell = watched[(int) ((from + i) % watched.length)];
			if (terrain.get(cell) != look(level, cell))
				return true;
		}
		return false;
	}

	private byte look(Level level, long cell) {
		if (!level.isLoaded(at.set(cell)))
			return UNLOADED;
		BlockState state = level.getBlockState(at);
		if (state.isAir() || state.is(DomeContent.FIELD) || state.is(DomeContent.EMITTER) || IsEmittedBlockProcedure.execute(state))
			return OPEN;
		if (state.isCollisionShapeFullBlock(level, at) || state.getBlock() instanceof CrossCollisionBlock || state.getBlock() instanceof WallBlock)
			return WALL;
		// Losas y escaleras tambien hacen de pared, de suelo y de techo; una puerta o una alfombra, no.
		VoxelShape shape = state.getCollisionShape(level, at);
		return !shape.isEmpty() && shape.bounds().getXsize() * shape.bounds().getYsize() * shape.bounds().getZsize() > 0.45 ? WALL : OPEN;
	}

	public boolean isOpen(long cell) {
		return terrain.get(cell) == OPEN;
	}

	private boolean isOpen(Level level, long cell) {
		byte known = terrain.get(cell);
		if (known < 0) {
			known = look(level, cell);
			terrain.put(cell, known);
			incomplete |= known == UNLOADED;
		}
		return known == OPEN;
	}

	private static long move(long cell, Direction.Axis axis, int steps) {
		return BlockPos.offset(cell, axis == Direction.Axis.X ? steps : 0, axis == Direction.Axis.Y ? steps : 0, axis == Direction.Axis.Z ? steps : 0);
	}

	private boolean find(Level level) {
		long start = center.asLong();
		do {
			if (ceiling > MAX_CEILING)
				return false;
			ceiling++;
		} while (isOpen(level, move(start, Direction.Axis.Y, ceiling)));
		ceiling--;
		LongArrayList own = ownSection(level, start);
		if (own == null || !flood(level, Math.max(radius, PROBE)))
			return false;
		int width = 0;
		for (Direction.Axis axis : AXES)
			width = Math.max(width, extent(own, axis));
		boolean open = false;
		for (Cap cap : caps)
			open |= cap.cells.size() >= own.size() * MIN_OPENING;
		if (!open || (double) inside.size() / own.size() < MIN_LENGTH * width)
			return false;
		return radius >= PROBE || flood(level, radius) && !caps.isEmpty();
	}

	/** El corte vertical del tunel donde esta el emisor o, si es un cruce, el mas cercano. */
	@Nullable
	private LongArrayList ownSection(Level level, long start) {
		for (int away = 0; away <= MAX_SPAN / 2 + 1; away++) {
			LongArrayList best = null;
			for (int i = 0; i < (away == 0 ? 1 : 4); i++) {
				long cell = move(start, i < 2 ? Direction.Axis.X : Direction.Axis.Z, i % 2 == 0 ? away : -away);
				if (!isOpen(level, cell))
					continue;
				for (Direction.Axis axis : AXES) {
					LongArrayList section = axis == Direction.Axis.Y ? null : section(level, cell, axis);
					if (section != null && (best == null || section.size() < best.size()))
						best = section;
				}
			}
			if (best != null)
				return best;
		}
		return null;
	}

	private static int extent(LongList cells, Direction.Axis axis) {
		int least = Integer.MAX_VALUE, most = Integer.MIN_VALUE;
		for (long cell : cells) {
			int at = axis.choose(BlockPos.getX(cell), BlockPos.getY(cell), BlockPos.getZ(cell));
			least = Math.min(least, at);
			most = Math.max(most, at);
		}
		return most - least + 1;
	}

	/** Lo que hay libre en el plano que pasa por esa posicion, o null si no queda entre paredes. */
	@Nullable
	private LongArrayList section(Level level, long cell, Direction.Axis normal) {
		LongArrayList cells = new LongArrayList();
		LongOpenHashSet seen = new LongOpenHashSet();
		cells.add(cell);
		seen.add(cell);
		for (int i = 0; i < cells.size(); i++) {
			for (Direction side : Direction.values()) {
				long next = BlockPos.offset(cells.getLong(i), side);
				if (side.getAxis() != normal && !seen.contains(next) && isOpen(level, next)) {
					seen.add(next);
					cells.add(next);
				}
			}
			if (cells.size() > MAX_SECTION)
				return null;
		}
		for (Direction.Axis axis : AXES) {
			if (extent(cells, axis) > MAX_SPAN)
				return null;
		}
		return cells;
	}

	/** Recorre el tunel y va cerrandolo donde se acaba. Devuelve si ha quedado cerrado del todo. */
	private boolean flood(Level level, int limit) {
		caps = new ArrayList<>();
		capCells.clear();
		for (int i = 0; i <= MAX_CAPS; i++) {
			long end = spread(level, limit);
			if (end == NONE) {
				if (inside.size() > MAX_CELLS)
					return false;
				finish();
				return true;
			}
			Cap cap = seal(level, end);
			if (cap == null)
				return false;
			caps.add(cap);
			capCells.addAll(cap.cells);
		}
		return false;
	}

	/** Avanza desde el emisor. Devuelve la ultima posicion antes de salirse, o NONE si no se sale. */
	private long spread(Level level, int limit) {
		inside.clear();
		parents.clear();
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		inside.put(center.asLong(), 0);
		queue.enqueue(center.asLong());
		while (!queue.isEmpty() && inside.size() <= MAX_CELLS) {
			long cell = queue.dequeueLong();
			if (capCells.contains(cell))
				continue;
			int distance = inside.get(cell) + 1;
			// Primero de frente y luego en diagonal, para que el camino sea el mas recto.
			for (int axes = 1; axes <= 2; axes++) {
				for (int side = 0; side < 27; side++) {
					int dx = side % 3 - 1, dy = side / 3 % 3 - 1, dz = side / 9 - 1;
					if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != axes)
						continue;
					long next = BlockPos.offset(cell, dx, dy, dz);
					if (inside.containsKey(next) || !isOpen(level, next))
						continue;
					// En diagonal no se cuela entre dos esquinas.
					if (axes == 2 && !(isOpen(level, dx == 0 ? BlockPos.offset(cell, 0, dy, 0) : BlockPos.offset(cell, dx, 0, 0)) && isOpen(level, dz == 0 ? BlockPos.offset(cell, 0, dy, 0) : BlockPos.offset(cell, 0, 0, dz))))
						continue;
					if (!capCells.contains(next) && (distance > limit || isExposed(level, next)))
						return cell;
					inside.put(next, distance);
					parents.put(next, cell);
					queue.enqueue(next);
				}
			}
		}
		return NONE;
	}

	/** Bloques libres seguidos que hay en esa direccion pasando por esa posicion, contando pocos mas de los que caben en un tunel. */
	private int run(Level level, long cell, Direction.Axis axis) {
		int run = 1;
		for (int way = -1; way <= 1; way += 2) {
			for (int i = 1; i <= MAX_SPAN && isOpen(level, move(cell, axis, i * way)); i++)
				run++;
		}
		return run;
	}

	private boolean isNarrow(Level level, long cell) {
		return run(level, cell, Direction.Axis.Y) <= MAX_SPAN || run(level, cell, Direction.Axis.X) <= MAX_SPAN && run(level, cell, Direction.Axis.Z) <= MAX_SPAN;
	}

	/** Si esa posicion ya es el exterior: no tiene paredes ni techo cerca, ni es el cruce de dos tuneles. */
	private boolean isExposed(Level level, long cell) {
		byte known = exposed.get(cell);
		if (known >= 0)
			return known == 1;
		if (isNarrow(level, cell)) {
			exposed.put(cell, (byte) 0);
			return false;
		}
		LongArrayList pocket = new LongArrayList();
		LongOpenHashSet seen = new LongOpenHashSet();
		pocket.add(cell);
		seen.add(cell);
		for (int i = 0; i < pocket.size() && pocket.size() <= MAX_POCKET; i++) {
			for (Direction side : Direction.values()) {
				long next = BlockPos.offset(pocket.getLong(i), side);
				if (!seen.contains(next) && isOpen(level, next) && !isNarrow(level, next)) {
					seen.add(next);
					pocket.add(next);
				}
			}
		}
		byte out = (byte) (pocket.size() > MAX_POCKET ? 1 : 0);
		for (long other : pocket)
			exposed.put(other, out);
		return out == 1;
	}

	/** El corte entre paredes mas cercano a esa posicion, volviendo hacia el emisor, o null si no hay. */
	@Nullable
	private Cap seal(Level level, long end) {
		long start = center.asLong();
		for (long cell = end; cell != NONE && inside.get(cell) >= MIN_DISTANCE; cell = parents.get(cell)) {
			Cap best = null;
			double least = Double.MAX_VALUE;
			long back = cell;
			for (int i = 0; i < 3 && parents.containsKey(back); i++)
				back = parents.get(back);
			for (Direction.Axis axis : AXES) {
				LongArrayList section = section(level, cell, axis);
				if (section == null || section.contains(start))
					continue;
				// De igual tamano, el que corta el camino por el que se llega.
				int along = Math.abs(axis.choose(BlockPos.getX(cell), BlockPos.getY(cell), BlockPos.getZ(cell)) - axis.choose(BlockPos.getX(back), BlockPos.getY(back), BlockPos.getZ(back)));
				double score = section.size() * (along >= 2 ? 1 : 2);
				if (score < least && canHold(level, section)) {
					least = score;
					best = new Cap(section, Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE), 0);
				}
			}
			if (best != null)
				return best;
		}
		return null;
	}

	/** Si cabe campo en al menos la mitad: en una puerta, por ejemplo, no. */
	private boolean canHold(Level level, LongList section) {
		int free = 0;
		for (long cell : section) {
			BlockState state = level.getBlockState(at.set(cell));
			if (state.is(DomeContent.FIELD) || DomeReach.canHold(state))
				free++;
		}
		return free * 2 >= section.size();
	}

	/** Deja solo los cierres a los que se llega, y calcula hacia donde queda el exterior de cada uno. */
	private void finish() {
		List<Cap> reached = new ArrayList<>();
		for (Cap cap : caps) {
			int nearest = Integer.MAX_VALUE;
			for (long cell : cap.cells) {
				if (inside.containsKey(cell))
					nearest = Math.min(nearest, inside.get(cell));
			}
			if (nearest == Integer.MAX_VALUE)
				continue;
			Direction.Axis normal = cap.out.getAxis();
			int side = 0;
			for (long cell : cap.cells) {
				if (isInterior(move(cell, normal, -1)))
					side++;
				if (isInterior(move(cell, normal, 1)))
					side--;
			}
			reached.add(new Cap(cap.cells, Direction.fromAxisAndDirection(normal, side >= 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE), nearest));
		}
		caps = reached;
		capCells.removeIf((long cell) -> !inside.containsKey(cell));
		for (Cap cap : caps)
			capCells.addAll(cap.cells);
	}

	/** Las posiciones de los cierres de unos tuneles, sin las que quedan dentro de otro. */
	public static Long2ByteMap capCells(Iterable<DomeTunnel> tunnels) {
		Long2ByteMap cells = new Long2ByteOpenHashMap();
		for (DomeTunnel tunnel : tunnels) {
			for (Cap cap : tunnel.isValid() ? tunnel.caps : List.<Cap>of()) {
				for (long cell : cap.cells) {
					boolean joined = false;
					for (DomeTunnel other : tunnels)
						joined |= other != tunnel && other.isValid() && other.isInterior(cell);
					if (!joined)
						cells.put(cell, (byte) cap.out.get3DDataValue());
				}
			}
		}
		return cells;
	}
}
