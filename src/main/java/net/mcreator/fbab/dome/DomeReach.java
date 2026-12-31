package net.mcreator.fbab.dome;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.LongPredicate;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BambooSaplingBlock;
import net.minecraft.world.level.block.BigDripleafStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.HangingMossBlock;
import net.minecraft.world.level.block.HangingRootsBlock;
import net.minecraft.world.level.block.SporeBlossomBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import net.mcreator.fbab.procedures.IsEmittedBlockProcedure;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/**
 * Hasta donde llega el campo de un domo, y con cuanta fuerza. Como las demas luces, no atraviesa
 * los bloques solidos: se puede pasar por debajo excavando un tunel.
 *
 * Al aire libre el campo tiene toda su fuerza. Donde entra por una abertura se va debilitando
 * hasta desaparecer: aguanta unos bloques, mas cuanto mas ancha es la abertura. Por un agujero
 * del techo cae recto, siguiendo la esfera; por un lado que da al aire libre, como el borde de
 * una plataforma o el paso bajo un puente, se extiende en todas direcciones.
 *
 * Lo calculan igual el servidor, para poner los bloques, y el cliente, para dibujarlos. Solo hay
 * que repetirlo si cambia el terreno.
 */
public final class DomeReach {
	/** Parte de la esfera que debe tener un trozo separado de los demas para llevar campo. */
	private static final double MIN_SHARE = 0.08;
	/** Bloques que aguanta el campo tras una abertura, y cuantos mas por cada bloque que mida de ancho. */
	private static final float SPAN = 4.4f, SPAN_PER_BLOCK = 0.26f;
	/** Lo mismo en las muy anchas: bajo una plataforma, un domo de cualquier tamano se queda sin cerrar solo al final. */
	private static final float WIDE_SPAN_PER_BLOCK = 0.42f;
	/** Desde este ancho, un hueco a cielo abierto no debilita el campo. */
	private static final int STRONG_WIDTH = 8;
	/** Parte de la vuelta al domo que debe estar al aire libre, a una altura, para entrar de lado bajo un techo. */
	private static final double WIDE_SHARE = 0.25;
	/** Fuerza, en bloques que le quedan por avanzar: la del campo entero, la minima para que haya bloque y la ultima que se calcula. */
	public static final float FULL = 100, HOLD = 0.5f, FLOOR = -3;
	private static final float NONE = -100;
	/** THIN es terreno que apenas ocupa sitio, como una antorcha o una valla. */
	private static final int SOLID = 0, OPEN = 1, COVERED = 2, THIN = 3;
	/** Parte de su sitio que debe ocupar un bloque para que el brillo del borde salga de el. */
	private static final double THIN_VOLUME = 0.45;

	private final List<Dome> union = new ArrayList<>();
	/** Como era cada posicion del borde al calcularlo: el domo al que pertenece * 4 + tipo. */
	private final Long2IntOpenHashMap kinds = new Long2IntOpenHashMap();
	private final Long2FloatOpenHashMap energy = new Long2FloatOpenHashMap();
	private final LongArrayList solids = new LongArrayList();
	private final long time;

	/** El campo de ese domo y de todos los que forman uno solo con el. */
	public DomeReach(Level level, Collection<Dome> all, Dome origin) {
		kinds.defaultReturnValue(-1);
		energy.defaultReturnValue(NONE);
		time = level.getGameTime();
		union.add(origin);
		for (int i = 0; i < union.size(); i++) {
			for (Dome dome : all) {
				if (!union.contains(dome) && dome.overlaps(union.get(i)))
					union.add(dome);
			}
		}
		compute(level);
	}

	public List<Dome> union() {
		return union;
	}

	/** Ticks desde que se calculo. */
	public long age(Level level) {
		return level.getGameTime() - time;
	}

	/** Si en esa posicion hay fuerza para un bloque de campo. */
	public boolean holds(long cell) {
		return energy.get(cell) >= HOLD;
	}

	/** Si esa posicion es del borde, tenga campo o no. */
	public boolean isShell(long cell) {
		return kinds.get(cell) >= 0;
	}

	/** Si esa posicion es del borde y la ocupa el terreno. */
	public boolean isSolid(long cell) {
		int kind = kinds.get(cell);
		return kind >= 0 && isTerrain(kind & 3);
	}

	/** Si lo que la ocupa es tan fino que la cupula se ve a su alrededor. */
	public boolean isThin(long cell) {
		int kind = kinds.get(cell);
		return kind >= 0 && (kind & 3) == THIN;
	}

	private static boolean isTerrain(int kind) {
		return kind == SOLID || kind == THIN;
	}

	/** Posiciones del borde que ocupa el terreno. */
	public LongList solids() {
		return solids;
	}

	/** Fuerza de cada posicion a la que llega el campo, y de las que hay justo despues del final. */
	public Long2FloatMap energy() {
		return energy;
	}

	/** Si ha cambiado el terreno en alguna de esas posiciones del borde de ese domo, contadas desde una y dando la vuelta. */
	public boolean isStale(Level level, Dome dome, long from, int count) {
		long[] shell = Dome.shell(dome.radius());
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < Math.min(count, shell.length); i++) {
			pos.set(shell[(int) ((from + i) % shell.length)]).move(dome.center());
			int kind = kinds.get(pos.asLong());
			if (kind >= 0 && level.isLoaded(pos) && (kind & 3) != kindOf(level, union.get(kind >> 2), pos))
				return true;
		}
		return false;
	}

	/** Si es un haz de energia, que cruza el campo ocupando su sitio. */
	public static boolean isBeam(BlockState state) {
		return state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE);
	}

	/** Si el campo puede ocupar el sitio de ese bloque. */
	public static boolean canHold(BlockState state) {
		return state.isAir() || isPlant(state) || state.canBeReplaced() && !IsEmittedBlockProcedure.execute(state);
	}

	/** Las flores, los brotes o las algas altas no se pueden reemplazar a mano, pero no paran a nadie: sin campo ahi quedaria un hueco. */
	private static boolean isPlant(BlockState state) {
		Block block = state.getBlock();
		boolean plant = block instanceof VegetationBlock || block instanceof GrowingPlantBlock || block instanceof SugarCaneBlock || block instanceof BambooSaplingBlock || block instanceof BigDripleafStemBlock || block instanceof HangingMossBlock
				|| block instanceof HangingRootsBlock || block instanceof SporeBlossomBlock;
		return plant && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
	}

	/** Si la planta suelta algo cuando el campo ocupa su sitio. La hierba y las algas no: serian cientos de objetos. */
	static boolean isDropped(BlockState state) {
		return isPlant(state) && !state.canBeReplaced() && !isKelp(state);
	}

	static boolean isKelp(BlockState state) {
		return state.is(Blocks.KELP) || state.is(Blocks.KELP_PLANT);
	}

	/** Si deja seguir al campo, aunque no pueda ocupar su sitio: ni un puente que lo cruza ni un arbol lo cortan. */
	static boolean isOpen(Level level, BlockPos pos) {
		if (!level.isLoaded(pos))
			return true;
		BlockState state = level.getBlockState(pos);
		return state.isAir() || state.is(DomeContent.FIELD) || isPlant(state) || state.canBeReplaced() || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS) || IsEmittedBlockProcedure.execute(state);
	}

	private static int kindOf(Level level, Dome dome, BlockPos pos) {
		if (!isOpen(level, pos))
			return isThin(level, pos) ? THIN : SOLID;
		return isCovered(level, dome, pos) ? COVERED : OPEN;
	}

	private static boolean isThin(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.isCollisionShapeFullBlock(level, pos))
			return false;
		double volume = 0;
		for (AABB box : state.getShape(level, pos).toAabbs())
			volume += box.getXsize() * box.getYsize() * box.getZsize();
		return volume < THIN_VOLUME;
	}

	/** Si tiene techo por debajo de la cima del domo. */
	private static boolean isCovered(Level level, Dome dome, BlockPos pos) {
		int top = Math.min(dome.center().getY() + dome.radius(), level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) - 1);
		BlockPos.MutableBlockPos above = pos.mutable();
		while (above.getY() < top) {
			if (!isOpen(level, above.move(Direction.UP)))
				return true;
		}
		return false;
	}

	static float span(int width) {
		return Math.max(SPAN + SPAN_PER_BLOCK * width, WIDE_SPAN_PER_BLOCK * width);
	}

	private void compute(Level level) {
		int[][] rings = new int[union.size()][];
		LongOpenHashSet open = new LongOpenHashSet();
		LongArrayList covered = new LongArrayList();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < union.size(); i++) {
			Dome dome = union.get(i);
			rings[i] = new int[dome.radius() * 2 + 1];
			List<Dome> near = union.stream().filter(dome::overlaps).toList();
			for (long offset : Dome.shell(dome.radius())) {
				pos.set(offset).move(dome.center());
				long cell = pos.asLong();
				if (near.size() > 1 && (kinds.containsKey(cell) || !Dome.isShell(near, pos.getX(), pos.getY(), pos.getZ())))
					continue;
				int kind = kindOf(level, dome, pos);
				kinds.put(cell, i * 4 + kind);
				rings[i][BlockPos.getY(offset) + dome.radius()]++;
				if (kind == OPEN) {
					open.add(cell);
				} else if (kind == COVERED) {
					covered.add(cell);
				} else {
					solids.add(cell);
				}
			}
		}
		// Lo que esta a cielo abierto, sin los trozos sueltos.
		LongOpenHashSet main = new LongOpenHashSet(open.size());
		while (!open.isEmpty()) {
			int[] counts = new int[union.size()];
			LongArrayList piece = takePiece(open, false);
			for (long cell : piece)
				counts[kinds.get(cell) >> 2]++;
			boolean lit = false;
			for (int i = 0; i < counts.length; i++)
				lit |= counts[i] >= Dome.shell(union.get(i).radius()).length * MIN_SHARE;
			if (lit) {
				main.addAll(piece);
			} else {
				covered.addAll(piece);
			}
		}
		if (main.isEmpty())
			return;
		// A cada altura, los tramos anchos tienen toda la fuerza; los demas son huecos por los que se cuela.
		LongSet wide = new LongOpenHashSet(), weak = new LongOpenHashSet();
		LongOpenHashSet left = new LongOpenHashSet(main);
		while (!left.isEmpty()) {
			LongArrayList arc = takePiece(left, true);
			long first = arc.getLong(0);
			int owner = kinds.get(first) >> 2;
			Dome dome = union.get(owner);
			double share = WIDE_SHARE * rings[owner][BlockPos.getY(first) - dome.center().getY() + dome.radius()];
			if (arc.size() >= share)
				wide.addAll(arc);
			if (arc.size() >= Math.min(STRONG_WIDTH, share)) {
				for (long cell : arc)
					energy.put(cell, FULL);
			} else {
				weak.addAll(arc);
			}
		}
		if (!weak.isEmpty())
			spread(entries(weak, false, cell -> energy.get(cell) == FULL), weak::contains);
		if (covered.isEmpty())
			return;
		fall(level, covered, main);
		spread(entries(covered, true, wide::contains), cell -> !isTerrain(kinds.get(cell) & 3));
	}

	/** Las posiciones pegadas a otras que cumplen una condicion, con el ancho de la abertura que forman. */
	private static Long2IntMap entries(LongCollection cells, boolean sideways, LongPredicate source) {
		LongOpenHashSet entries = new LongOpenHashSet();
		for (long cell : cells) {
			int x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell), up = sideways ? 0 : 1;
			boolean found = false;
			for (int dy = -up; dy <= up && !found; dy++) {
				for (int side = 0; side < 9 && !found; side++)
					found = source.test(BlockPos.asLong(x + side % 3 - 1, y + dy, z + side / 3 - 1));
			}
			if (found)
				entries.add(cell);
		}
		return widths(entries);
	}

	private static Long2IntMap widths(LongOpenHashSet entries) {
		Long2IntMap widths = new Long2IntOpenHashMap();
		while (!entries.isEmpty()) {
			LongArrayList entry = takePiece(entries, false);
			for (long cell : entry)
				widths.put(cell, entry.size());
		}
		return widths;
	}

	/** Extiende el campo desde unas aberturas, perdiendo fuerza con la distancia. */
	private void spread(Long2IntMap entries, LongPredicate allowed) {
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		for (Long2IntMap.Entry entry : entries.long2IntEntrySet()) {
			if (raise(entry.getLongKey(), span(entry.getIntValue()) - 1))
				queue.enqueue(entry.getLongKey());
		}
		while (!queue.isEmpty()) {
			long cell = queue.dequeueLong();
			float strength = energy.get(cell);
			for (int side = 0; side < 27; side++) {
				int axes = (side % 3 == 1 ? 0 : 1) + (side / 3 % 3 == 1 ? 0 : 1) + (side / 9 == 1 ? 0 : 1);
				float next = strength - (axes == 1 ? 1 : axes == 2 ? 1.414f : 1.732f);
				if (axes == 0 || next < FLOOR)
					continue;
				long other = neighbor(cell, side);
				if (kinds.containsKey(other) && allowed.test(other) && raise(other, next))
					queue.enqueue(other);
			}
		}
	}

	private boolean raise(long cell, float strength) {
		if (strength < FLOOR || strength <= energy.get(cell) + 0.001f)
			return false;
		energy.put(cell, strength);
		return true;
	}

	/** El campo que baja desde la cima, por la superficie de la esfera, y entra bajo un techo. */
	private void fall(Level level, LongArrayList covered, LongSet main) {
		record Fall(long cell, long from, long entry, float length) {
		}
		List<Fall> falls = new ArrayList<>();
		LongOpenHashSet entries = new LongOpenHashSet();
		BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
		// Ninguna abertura es mas ancha que todas las posiciones techadas que tocan el campo.
		float longest = span(entries(covered, false, main::contains).size()) - FLOOR;
		for (long cell : covered) {
			Dome dome = union.get(kinds.get(cell) >> 2);
			BlockPos center = dome.center();
			double x = BlockPos.getX(cell) - center.getX(), y = BlockPos.getY(cell) - center.getY(), z = BlockPos.getZ(cell) - center.getZ();
			double flat = Math.sqrt(x * x + z * z), radius = Math.sqrt(flat * flat + y * y), step = 0.5 / radius, start = Math.atan2(flat, y);
			if (flat == 0) {
				// Justo debajo de la cima no hay un lado por el que caiga: vale cualquiera.
				x = flat = 1;
				z = 0;
			}
			long last = cell;
			for (double angle = start - step; angle > 0 && (start - angle) * radius < longest; angle -= step) {
				double out = Math.sin(angle) * radius / flat;
				next.set(center.getX() + (int) Math.round(x * out), center.getY() + (int) Math.round(Math.cos(angle) * radius), center.getZ() + (int) Math.round(z * out));
				long above = next.asLong();
				if (above == last)
					continue;
				if (main.contains(above)) {
					falls.add(new Fall(cell, above, last, (float) (distance(above, last) + distance(cell, last))));
					if (energy.get(above) == FULL && last == cell)
						entries.add(cell);
					break;
				}
				if (!isOpen(level, next))
					break;
				last = above;
			}
		}
		Long2IntMap widths = widths(entries);
		for (Fall fall : falls) {
			float from = energy.get(fall.from);
			if (from == FULL) {
				int width = 1;
				for (int side = 0; side < 27; side++)
					width = Math.max(width, widths.get(neighbor(fall.entry, side)));
				from = span(width);
			}
			raise(fall.cell, from - fall.length);
		}
	}

	private static double distance(long a, long b) {
		return Math.sqrt(square(BlockPos.getX(a) - BlockPos.getX(b)) + square(BlockPos.getY(a) - BlockPos.getY(b)) + square(BlockPos.getZ(a) - BlockPos.getZ(b)));
	}

	private static double square(double value) {
		return value * value;
	}

	/** Las 27 posiciones que hay alrededor de una, contandola a ella. */
	private static long neighbor(long cell, int side) {
		return BlockPos.asLong(BlockPos.getX(cell) + side % 3 - 1, BlockPos.getY(cell) + side / 3 % 3 - 1, BlockPos.getZ(cell) + side / 9 - 1);
	}

	/** Saca un trozo de posiciones pegadas, tambien en diagonal; si se pide, solo a la misma altura. */
	static LongArrayList takePiece(LongOpenHashSet cells, boolean level) {
		LongArrayList piece = new LongArrayList();
		long first = cells.iterator().nextLong();
		cells.remove(first);
		piece.add(first);
		for (int i = 0; i < piece.size(); i++) {
			long cell = piece.getLong(i);
			int x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell), up = level ? 0 : 1;
			for (int dy = -up; dy <= up; dy++) {
				for (int dx = -1; dx <= 1; dx++) {
					for (int dz = -1; dz <= 1; dz++) {
						long next = BlockPos.asLong(x + dx, y + dy, z + dz);
						if (cells.remove(next))
							piece.add(next);
					}
				}
			}
		}
		return piece;
	}
}
