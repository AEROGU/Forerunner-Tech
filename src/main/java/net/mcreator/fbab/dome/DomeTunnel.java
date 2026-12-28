package net.mcreator.fbab.dome;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongPredicate;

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
import net.minecraft.tags.BlockTags;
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
 * Una grieta o una cueva no tienen cortes rectos asi. Entonces se busca, entre lo que queda bajo
 * techo, la superficie mas pequena que tapa todas sus salidas, aunque sea irregular.
 *
 * Una casa no es un tunel: sus puertas son mucho mas pequenas que ella. Un refugio abierto por delante si
 * se cierra, aunque sea corto y de techo fino.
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
	/** Parte de su corte que debe tener abierta un refugio, sin importar lo largo que sea. */
	private static final double MIN_MOUTH = 0.75;
	/** Un cierre no va pegado al emisor. */
	private static final int MIN_DISTANCE = 2;
	/** Bloques por tick a los que corre la energia por el techo. */
	public static final float STREAM_SPEED = 1.2f;

	/** Altura maxima del techo de una cueva, y bloques que se mira hacia arriba para saber si algo esta bajo techo. */
	private static final int MAX_CAVE_CEILING = 16, MAX_COVER = 24;
	/** Tamano de una cueva. Si no se cierra antes de llegar al maximo, es demasiado grande. */
	private static final int MAX_CAVE_CELLS = 12000, MIN_CAVE = 40;
	/** Bloques de roca que debe haber encima para estar bajo tierra, y en que parte del techo. */
	private static final int MIN_ROCK = 3;
	private static final double MIN_BURIED = 0.6;
	/** Paredes que debe haber por cada hueco: si no, el campo seria una burbuja alrededor del emisor. */
	private static final int MIN_WALLED = 2;
	/** Lo que cuesta tapar una posicion lejos del emisor, y lo que se anade segun lo cerca que este: mejor cerrar lejos. */
	private static final int FAR_COST = 8, NEAR_COST = 12, NO_LIMIT = 1 << 28;
	/** En una cueva pequena: hasta cuanto lo es, lo menos que debe quedar dentro, y desde que distancia ya da igual donde cerrar. */
	private static final int MAX_SMALL_CAVE = 2500, MIN_SMALL_CAVE = 18, SMALL_REACH = 6;

	/** FIXED deja pasar, pero el campo no puede ocupar su sitio; LEAVES no deja pasar, pero no es un techo. */
	private static final byte WALL = 0, OPEN = 1, UNLOADED = 2, FIXED = 3, LEAVES = 4;
	private static final long NONE = Long.MIN_VALUE;
	private static final Direction.Axis[] AXES = Direction.Axis.values();

	/**
	 * Un cierre: una pared de campo.
	 *
	 * @param out      hacia donde queda el exterior; en uno irregular, lo que mas se repite
	 * @param distance bloques desde el emisor, siguiendo el tunel
	 * @param flat     si es una pared recta, que toca las paredes del tunel por todo su borde
	 */
	public record Cap(LongList cells, Direction out, int distance, boolean flat) {
	}

	private final BlockPos center;
	private final int radius;
	private final long time;
	private final boolean valid;
	private boolean incomplete;
	/** Lo mas cerca del emisor que puede ir un cierre recto. */
	private int gap = MIN_DISTANCE;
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
	private final Terrain source;

	/** Lo que hay en cada posicion. */
	@FunctionalInterface
	interface Terrain {
		byte look(long cell);
	}

	public DomeTunnel(Level level, BlockPos center, int radius) {
		this(terrain(level), center, radius, level.getGameTime());
	}

	DomeTunnel(Terrain source, BlockPos center, int radius, long time) {
		this.source = source;
		this.center = center.immutable();
		this.radius = radius;
		this.time = time;
		inside.defaultReturnValue(-1);
		parents.defaultReturnValue(NONE);
		terrain.defaultReturnValue((byte) -1);
		exposed.defaultReturnValue((byte) -1);
		valid = find();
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
		Terrain look = terrain(level);
		for (int i = 0; i < Math.min(count, watched.length); i++) {
			long cell = watched[(int) ((from + i) % watched.length)];
			if (terrain.get(cell) != look.look(cell))
				return true;
		}
		return false;
	}

	private static Terrain terrain(Level level) {
		BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		return cell -> {
			if (!level.isLoaded(at.set(cell)))
				return UNLOADED;
			BlockState state = level.getBlockState(at);
			// El haz de energia cruza el campo: encenderlo o apagarlo no cambia por donde se cierra.
			if (state.is(DomeContent.FIELD) || DomeReach.canHold(state) || DomeReach.isBeam(state))
				return OPEN;
			if (state.is(DomeContent.EMITTER) || IsEmittedBlockProcedure.execute(state))
				return FIXED;
			if (state.is(BlockTags.LEAVES))
				return LEAVES;
			if (state.isCollisionShapeFullBlock(level, at) || state.getBlock() instanceof CrossCollisionBlock || state.getBlock() instanceof WallBlock)
				return WALL;
			// Losas y escaleras tambien hacen de pared, de suelo y de techo; una puerta o una alfombra, no.
			VoxelShape shape = state.getCollisionShape(level, at);
			return !shape.isEmpty() && shape.bounds().getXsize() * shape.bounds().getYsize() * shape.bounds().getZsize() > 0.45 ? WALL : FIXED;
		};
	}

	/** Si al calcularlo se podia pasar por ahi. */
	public boolean wasOpen(long cell) {
		byte known = terrain.get(cell);
		return known == OPEN || known == FIXED;
	}

	private byte look(long cell) {
		byte known = terrain.get(cell);
		if (known < 0) {
			known = source.look(cell);
			terrain.put(cell, known);
			incomplete |= known == UNLOADED;
		}
		return known;
	}

	private boolean isOpen(long cell) {
		byte known = look(cell);
		return known == OPEN || known == FIXED;
	}

	private static long move(long cell, Direction.Axis axis, int steps) {
		return BlockPos.offset(cell, axis == Direction.Axis.X ? steps : 0, axis == Direction.Axis.Y ? steps : 0, axis == Direction.Axis.Z ? steps : 0);
	}

	private boolean find() {
		long start = center.asLong();
		do {
			if (ceiling > MAX_CAVE_CEILING)
				return false;
			ceiling++;
		} while (isOpen(move(start, Direction.Axis.Y, ceiling)));
		ceiling--;
		// Lo que esta bajo tierra se cierra aunque sea tan ancho como largo; una casa, no.
		// Y si es tan corta que el cierre mas pequeno queda pegado al emisor, se cierra en las bocas.
		return ceiling <= MAX_CEILING && findTunnel(start) || findCave(start, false) && isBuried() && tidy(start) || findSmallCave(start) || findShelter(start);
	}

	/** Si es un tunel, o una cueva que se puede cerrar con paredes rectas. */
	private boolean findTunnel(long start) {
		LongArrayList own = ownSection(start);
		if (own == null || !flood(Math.max(radius, PROBE)))
			return false;
		int width = 0;
		for (Direction.Axis axis : AXES)
			width = Math.max(width, extent(own, axis));
		boolean open = false;
		for (Cap cap : caps)
			open |= cap.cells.size() >= own.size() * MIN_OPENING;
		if ((!open || (double) inside.size() / own.size() < MIN_LENGTH * width) && !isBuried())
			return false;
		return radius >= PROBE && !caps.isEmpty() || flood(radius) && !caps.isEmpty();
	}

	/** Si es una cueva pequena, con bocas no mas grandes que las de un tunel. */
	private boolean findSmallCave(long start) {
		if (ceiling > MAX_CEILING || !findCave(start, true))
			return false;
		for (Cap cap : caps) {
			for (Direction.Axis axis : AXES) {
				if (extent(cap.cells, axis) > MAX_SPAN)
					return false;
			}
		}
		return straighten() && isBuried(1, MIN_SMALL_CAVE);
	}

	/** Endereza lo que se pueda de una cueva que ya se sabe cerrar; si no sale bien, la deja como estaba. */
	private boolean tidy(long start) {
		return inside.size() > MAX_SMALL_CAVE || straighten() || findCave(start, false);
	}

	/** Si es un refugio: un hueco con techo, aunque sea fino, y con alguna boca casi tan grande como el. */
	private boolean findShelter(long start) {
		LongArrayList own = ceiling > MAX_CEILING ? null : ownSection(start);
		if (own == null)
			return false;
		gap = 1;
		if (!flood(Math.max(radius, PROBE)))
			return false;
		boolean mouth = false;
		for (Cap cap : caps)
			mouth |= cap.out.getAxis() != Direction.Axis.Y && cap.cells.size() >= own.size() * MIN_MOUTH;
		// Las paredes se cuentan antes de recortarlo al radio, para que no dependa de cual se elija.
		return mouth && isWalled(MIN_WALLED, MIN_SMALL_CAVE) && (radius >= PROBE || flood(radius)) && !caps.isEmpty();
	}

	/** Cambia los cierres quebrados por paredes rectas, donde quepan sin que haga falta mucho mas campo. Devuelve si ha quedado cerrada. */
	private boolean straighten() {
		List<Cap> straight = new ArrayList<>();
		for (Cap cap : List.copyOf(caps)) {
			if (extent(cap.cells, cap.out.getAxis()) == 1)
				continue;
			LongOpenHashSet before = new LongOpenHashSet(capCells);
			Cap best = null;
			for (Direction.Axis axis : AXES) {
				LongOpenHashSet tried = new LongOpenHashSet();
				for (long cell : cap.cells) {
					LongArrayList section = tried.contains(cell) ? null : section(cell, axis);
					if (section == null)
						continue;
					tried.addAll(section);
					if (section.size() * 2 > cap.cells.size() * 3 || best != null && section.size() >= best.cells.size() || !isFree(section))
						continue;
					capCells.removeAll(cap.cells);
					capCells.addAll(section);
					if (isSealed())
						best = new Cap(section, Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE), 0, true);
					capCells.clear();
					capCells.addAll(before);
				}
			}
			if (best != null) {
				capCells.removeAll(cap.cells);
				capCells.addAll(best.cells);
				straight.add(best);
			}
		}
		if (!isSealed())
			return false;
		capCells.removeIf((long cell) -> !inside.containsKey(cell));
		LongOpenHashSet left = new LongOpenHashSet(capCells);
		// Una pared recta llega hasta la roca aunque desde dentro no se alcance alguna esquina.
		for (Cap cap : straight)
			capCells.addAll(cap.cells);
		caps = new ArrayList<>();
		for (Cap cap : straight) {
			left.removeAll(cap.cells);
			Cap known = orient(cap);
			if (known != null)
				caps.add(known);
		}
		groupCaps(left);
		return true;
	}

	/** Si cabe campo en todas esas posiciones, y ninguna va pegada al emisor. */
	private boolean isFree(LongList cells) {
		for (long cell : cells) {
			if (look(cell) != OPEN || BlockPos.of(cell).distManhattan(center) < MIN_DISTANCE)
				return false;
		}
		return true;
	}

	/** Vuelve a recorrer la cueva con los cierres que hay ahora. Devuelve si no se sale por ningun sitio. */
	private boolean isSealed() {
		Long2ByteOpenHashMap covered = new Long2ByteOpenHashMap();
		covered.defaultReturnValue((byte) -1);
		boolean[] out = {false};
		spread(Integer.MAX_VALUE, MAX_SMALL_CAVE, cell -> {
			boolean within = capCells.contains(cell) || isCovered(cell, covered);
			out[0] |= !within;
			return within && !out[0];
		});
		return !out[0] && inside.size() <= MAX_SMALL_CAVE;
	}

	/** El corte vertical del tunel donde esta el emisor o, si es un cruce, el mas cercano. */
	@Nullable
	private LongArrayList ownSection(long start) {
		for (int away = 0; away <= MAX_SPAN / 2 + 1; away++) {
			LongArrayList best = null;
			for (int i = 0; i < (away == 0 ? 1 : 4); i++) {
				long cell = move(start, i < 2 ? Direction.Axis.X : Direction.Axis.Z, i % 2 == 0 ? away : -away);
				if (!isOpen(cell))
					continue;
				for (Direction.Axis axis : AXES) {
					LongArrayList section = axis == Direction.Axis.Y ? null : section(cell, axis);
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
	private LongArrayList section(long cell, Direction.Axis normal) {
		LongArrayList cells = new LongArrayList();
		LongOpenHashSet seen = new LongOpenHashSet();
		cells.add(cell);
		seen.add(cell);
		for (int i = 0; i < cells.size(); i++) {
			for (Direction side : Direction.values()) {
				long next = BlockPos.offset(cells.getLong(i), side);
				if (side.getAxis() != normal && !seen.contains(next) && isOpen(next)) {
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
	private boolean flood(int limit) {
		caps = new ArrayList<>();
		capCells.clear();
		for (int i = 0; i <= MAX_CAPS; i++) {
			long end = spread(limit);
			if (end == NONE) {
				if (inside.size() > MAX_CELLS)
					return false;
				finish();
				return true;
			}
			Cap cap = seal(end);
			if (cap == null)
				return false;
			caps.add(cap);
			capCells.addAll(cap.cells);
		}
		return false;
	}

	/** Avanza desde el emisor. Devuelve la ultima posicion antes de salirse, o NONE si no se sale. */
	private long spread(int limit) {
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
					if (inside.containsKey(next) || !isOpen(next))
						continue;
					// En diagonal no se cuela entre dos esquinas.
					if (axes == 2 && !(isOpen(dx == 0 ? BlockPos.offset(cell, 0, dy, 0) : BlockPos.offset(cell, dx, 0, 0)) && isOpen(dz == 0 ? BlockPos.offset(cell, 0, dy, 0) : BlockPos.offset(cell, 0, 0, dz))))
						continue;
					if (!capCells.contains(next) && (distance > limit || isExposed(next)))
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
	private int run(long cell, Direction.Axis axis) {
		int run = 1;
		for (int way = -1; way <= 1; way += 2) {
			for (int i = 1; i <= MAX_SPAN && isOpen(move(cell, axis, i * way)); i++)
				run++;
		}
		return run;
	}

	private boolean isNarrow(long cell) {
		return run(cell, Direction.Axis.Y) <= MAX_SPAN || run(cell, Direction.Axis.X) <= MAX_SPAN && run(cell, Direction.Axis.Z) <= MAX_SPAN;
	}

	/** Si esa posicion ya es el exterior: no tiene paredes ni techo cerca, ni es el cruce de dos tuneles. */
	private boolean isExposed(long cell) {
		byte known = exposed.get(cell);
		if (known >= 0)
			return known == 1;
		if (isNarrow(cell)) {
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
				if (!seen.contains(next) && isOpen(next) && !isNarrow(next)) {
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
	private Cap seal(long end) {
		long start = center.asLong();
		for (long cell = end; cell != NONE && inside.get(cell) >= gap; cell = parents.get(cell)) {
			Cap best = null;
			double least = Double.MAX_VALUE;
			long back = cell;
			for (int i = 0; i < 3 && parents.containsKey(back); i++)
				back = parents.get(back);
			for (Direction.Axis axis : AXES) {
				LongArrayList section = section(cell, axis);
				if (section == null || section.contains(start))
					continue;
				// De igual tamano, el que corta el camino por el que se llega.
				int along = Math.abs(axis.choose(BlockPos.getX(cell), BlockPos.getY(cell), BlockPos.getZ(cell)) - axis.choose(BlockPos.getX(back), BlockPos.getY(back), BlockPos.getZ(back)));
				double score = section.size() * (along >= 2 ? 1 : 2);
				if (score < least && canHold(section)) {
					least = score;
					best = new Cap(section, Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE), 0, true);
				}
			}
			if (best != null)
				return best;
		}
		return null;
	}

	/** Si cabe campo en al menos la mitad: en una puerta, por ejemplo, no. */
	private boolean canHold(LongList section) {
		int free = 0;
		for (long cell : section) {
			if (look(cell) == OPEN)
				free++;
		}
		return free * 2 >= section.size();
	}

	/** Deja solo los cierres a los que se llega, y calcula hacia donde queda el exterior de cada uno. */
	private void finish() {
		List<Cap> reached = new ArrayList<>();
		for (Cap cap : caps) {
			Cap known = orient(cap);
			if (known != null)
				reached.add(known);
		}
		caps = reached;
		capCells.removeIf((long cell) -> !inside.containsKey(cell));
		for (Cap cap : caps)
			capCells.addAll(cap.cells);
	}

	/** Un cierre recto con su distancia y el lado donde queda el exterior, o null si no se llega a el. */
	@Nullable
	private Cap orient(Cap cap) {
		int nearest = Integer.MAX_VALUE;
		for (long cell : cap.cells) {
			if (inside.containsKey(cell))
				nearest = Math.min(nearest, inside.get(cell));
		}
		if (nearest == Integer.MAX_VALUE)
			return null;
		Direction.Axis normal = cap.out.getAxis();
		int side = 0;
		for (long cell : cap.cells) {
			if (isInterior(move(cell, normal, -1)))
				side++;
			if (isInterior(move(cell, normal, 1)))
				side--;
		}
		return new Cap(cap.cells, Direction.fromAxisAndDirection(normal, side >= 0 ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE), nearest, true);
	}

	/** Si es un hueco bajo tierra: con roca gruesa encima y cerrado por los lados en su mayor parte. */
	private boolean isBuried() {
		return isBuried(MIN_WALLED, MIN_CAVE);
	}

	/** Lo mismo, con las paredes que debe haber por cada hueco y lo que debe quedar dentro. */
	private boolean isBuried(int walled, int least) {
		int roof = 0, thick = 0;
		for (long cell : inside.keySet()) {
			long above = BlockPos.offset(cell, Direction.UP);
			if (!isInterior(cell) || look(above) != WALL)
				continue;
			roof++;
			int depth = 1;
			while (depth < MIN_ROCK && look(move(above, Direction.Axis.Y, depth)) == WALL)
				depth++;
			if (depth == MIN_ROCK)
				thick++;
		}
		return roof > 0 && thick >= roof * MIN_BURIED && isWalled(walled, least);
	}

	/** Si tiene tantas paredes por cada hueco, y al menos ese tamano. */
	private boolean isWalled(int walled, int least) {
		int walls = 0, open = 0;
		for (long cell : inside.keySet()) {
			if (!isInterior(cell))
				continue;
			for (Direction side : Direction.Plane.HORIZONTAL) {
				long next = BlockPos.offset(cell, side);
				if (!isOpen(next)) {
					walls++;
				} else if (!isInterior(next)) {
					open++;
				}
			}
		}
		return walls >= open * walled && inside.size() >= least;
	}

	/** Si esta bajo algun techo. Las hojas de un arbol no lo son. */
	private boolean isCovered(long cell, Long2ByteOpenHashMap known) {
		LongArrayList column = new LongArrayList();
		byte covered = -1;
		for (long at = cell; covered < 0; at = BlockPos.offset(at, Direction.UP)) {
			byte state = look(at);
			if (state == WALL) {
				covered = 1;
			} else if (state == UNLOADED || column.size() > MAX_COVER) {
				covered = 0;
			} else {
				covered = known.get(at);
				column.add(at);
			}
		}
		for (long at : column)
			known.put(at, covered);
		return covered == 1;
	}

	/** Lo que se alcanza desde el emisor, en orden, sin pasar de los cierres ni de donde diga el filtro. */
	private void spread(int limit, int most, LongPredicate allowed) {
		inside.clear();
		parents.clear();
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		inside.put(center.asLong(), 0);
		queue.enqueue(center.asLong());
		while (!queue.isEmpty() && inside.size() <= most) {
			long cell = queue.dequeueLong();
			int distance = inside.get(cell) + 1;
			if (distance > limit || capCells.contains(cell))
				continue;
			for (int axes = 1; axes <= 2; axes++) {
				for (int side = 0; side < 27; side++) {
					int dx = side % 3 - 1, dy = side / 3 % 3 - 1, dz = side / 9 - 1;
					if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != axes)
						continue;
					long next = BlockPos.offset(cell, dx, dy, dz);
					if (inside.containsKey(next) || !isOpen(next))
						continue;
					// En diagonal no se cuela entre dos esquinas, ni de roca ni de campo.
					if (axes == 2 && !(isClear(dx == 0 ? BlockPos.offset(cell, 0, dy, 0) : BlockPos.offset(cell, dx, 0, 0)) && isClear(dz == 0 ? BlockPos.offset(cell, 0, dy, 0) : BlockPos.offset(cell, 0, 0, dz))))
						continue;
					if (!allowed.test(next))
						continue;
					inside.put(next, distance);
					parents.put(next, cell);
					queue.enqueue(next);
				}
			}
		}
	}

	private boolean isClear(long cell) {
		return isOpen(cell) && !capCells.contains(cell);
	}

	/** Cierra una cueva o una grieta: tapa con la menor superficie posible todo lo que da al exterior o queda fuera de alcance. En una pequena, lejos del emisor aunque haga falta mas. */
	private boolean findCave(long start, boolean small) {
		caps = new ArrayList<>();
		capCells.clear();
		Long2ByteOpenHashMap covered = new Long2ByteOpenHashMap();
		covered.defaultReturnValue((byte) -1);
		spread(radius, MAX_CAVE_CELLS, cell -> isCovered(cell, covered));
		int count = inside.size();
		if (count > (small ? MAX_SMALL_CAVE : MAX_CAVE_CELLS))
			return false;
		long[] cells = inside.keySet().toLongArray();
		Long2IntOpenHashMap index = new Long2IntOpenHashMap(count);
		index.defaultReturnValue(-1);
		for (int i = 0; i < count; i++)
			index.put(cells[i], i);
		// Cada posicion son dos nodos, y pasar de uno a otro cuesta lo que cueste taparla.
		MinCut cut = new MinCut(2 * count + 1, 9 * count);
		boolean leaks = false;
		for (int i = 0; i < count; i++) {
			int distance = inside.get(cells[i]);
			cut.connect(2 * i, 2 * i + 1, distance < MIN_DISTANCE || look(cells[i]) != OPEN ? NO_LIMIT : cost(distance, small));
			boolean leak = false;
			for (Direction side : Direction.values()) {
				long next = BlockPos.offset(cells[i], side);
				int other = index.get(next);
				if (other >= 0) {
					cut.connect(2 * i + 1, 2 * other, NO_LIMIT);
				} else {
					leak |= isOpen(next);
				}
			}
			if (leak)
				cut.connect(2 * i + 1, 2 * count, NO_LIMIT);
			leaks |= leak;
		}
		if (!leaks || !cut.solve(2 * index.get(start), 2 * count, NO_LIMIT))
			return false;
		for (int i = 0; i < count; i++) {
			if (!cut.reachesEnd(2 * i) && cut.reachesEnd(2 * i + 1))
				capCells.add(cells[i]);
		}
		// El camino puede ser algo mas largo que antes: ahora rodea los cierres.
		spread(Integer.MAX_VALUE, MAX_CAVE_CELLS, cell -> index.containsKey(cell));
		capCells.removeIf((long cell) -> !inside.containsKey(cell));
		groupCaps(new LongOpenHashSet(capCells));
		return true;
	}

	/** Lo que cuesta tapar una posicion a esa distancia del emisor. */
	private int cost(int distance, boolean small) {
		if (!small)
			return FAR_COST + NEAR_COST * (radius - distance) / radius;
		int near = Math.min(distance, SMALL_REACH);
		return FAR_COST * SMALL_REACH * SMALL_REACH / (near * near);
	}

	/** Junta en un cierre las posiciones que se tocan, y vacia el conjunto. */
	private void groupCaps(LongOpenHashSet left) {
		while (!left.isEmpty()) {
			LongArrayList group = new LongArrayList();
			long first = left.iterator().nextLong();
			left.remove(first);
			group.add(first);
			int nearest = Integer.MAX_VALUE;
			int[] ways = new int[6];
			for (int i = 0; i < group.size(); i++) {
				long cell = group.getLong(i);
				nearest = Math.min(nearest, inside.get(cell));
				for (int side = 0; side < 27; side++) {
					long next = BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
					if (left.remove(next))
						group.add(next);
				}
				for (Direction side : Direction.values()) {
					if (isInterior(BlockPos.offset(cell, side)))
						ways[side.getOpposite().get3DDataValue()]++;
				}
			}
			int most = 0;
			for (int i = 1; i < 6; i++)
				most = ways[i] > ways[most] ? i : most;
			Direction out = Direction.from3DDataValue(most);
			boolean flat = extent(group, out.getAxis()) == 1;
			for (long cell : group) {
				for (Direction side : Direction.values()) {
					long next = BlockPos.offset(cell, side);
					flat &= side.getAxis() == out.getAxis() ? side == out || isInterior(next) : capCells.contains(next) || !isOpen(next);
				}
			}
			caps.add(new Cap(group, out, nearest, flat));
		}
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
