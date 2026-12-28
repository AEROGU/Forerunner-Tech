package net.mcreator.fbab.dome;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Evapora el agua de dentro de un domo, y de los que forman uno solo con el: una onda que sale de
 * los emisores y se la lleva en unos pocos ticks.
 *
 * Solo alcanza hasta donde manda el campo: lo que esta a cielo abierto bajo la cupula y lo que tiene
 * campo al otro lado, visto desde el emisor. Bajo tierra, donde no hay campo, solo entra unos bloques
 * por las aberturas, mas cuanto mas anchas son, igual que se debilita el propio campo.
 */
final class DomeDrain {
	/** Ticks que se espera para quitar el agua que se haya movido mientras tanto. */
	private static final int SETTLE_TICKS = 12;
	/** Los vecinos no se enteran hasta el final: si no, el agua que queda echaria a correr. */
	private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

	/** De donde se quita: de unos domos o, si no, de unos tuneles. */
	@Nullable
	private final DomeReach reach;
	private final List<DomeTunnel> tunnels;
	private final List<LongList> waves = new ArrayList<>();
	private int age;

	/** Vacia un tunel cerrado: solo lo que queda entre sus cierres. */
	DomeDrain(ServerLevel level, List<DomeTunnel> tunnels) {
		reach = null;
		this.tunnels = tunnels;
		int ticks = tunnelTicks(tunnels);
		for (int i = 0; i < ticks; i++)
			waves.add(new LongArrayList());
		for (long cell : find(level, tunnels))
			waves.get(Math.min(ticks - 1, distance(tunnels, cell) * ticks / length(tunnels))).add(cell);
	}

	private static int length(List<DomeTunnel> tunnels) {
		int length = 1;
		for (DomeTunnel tunnel : tunnels)
			length = Math.max(length, tunnel.radius());
		return length;
	}

	private static int tunnelTicks(List<DomeTunnel> tunnels) {
		return Dome.burstTicks(length(tunnels));
	}

	/** Bloques hasta el emisor mas cercano, siguiendo el tunel. */
	private static int distance(List<DomeTunnel> tunnels, long cell) {
		int least = Integer.MAX_VALUE;
		for (DomeTunnel tunnel : tunnels) {
			for (int i = -1; i < 6; i++) {
				int distance = tunnel.inside().get(i < 0 ? cell : BlockPos.offset(cell, Direction.from3DDataValue(i)));
				if (distance >= 0)
					least = Math.min(least, distance);
			}
		}
		return least == Integer.MAX_VALUE ? 0 : least;
	}

	/** Las posiciones con agua de dentro de unos tuneles, y las losas y demas mojadas de sus paredes. */
	static LongList find(ServerLevel level, List<DomeTunnel> tunnels) {
		LongArrayList water = new LongArrayList();
		LongOpenHashSet seen = new LongOpenHashSet();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (DomeTunnel tunnel : tunnels) {
			for (long cell : tunnel.inside().keySet()) {
				if (!tunnel.isInterior(cell))
					continue;
				for (int i = -1; i < 6; i++) {
					long at = i < 0 ? cell : BlockPos.offset(cell, Direction.from3DDataValue(i));
					if (i >= 0 && (tunnel.inside().containsKey(at) || tunnel.isOpen(at)) || !seen.add(at) || !level.isLoaded(pos.set(at)))
						continue;
					if (isWet(level.getBlockState(pos)))
						water.add(at);
				}
			}
		}
		return water;
	}

	DomeDrain(ServerLevel level, DomeReach reach) {
		this.reach = reach;
		tunnels = List.of();
		int ticks = burstTicks(reach.union());
		for (int i = 0; i < ticks; i++)
			waves.add(new LongArrayList());
		for (long cell : find(level, reach))
			waves.get(Math.min(ticks - 1, (int) (depth(cell) * ticks))).add(cell);
	}

	/** Ticks que tarda la onda en llegar a la cupula. */
	static int burstTicks(List<Dome> union) {
		int radius = 0;
		for (Dome dome : union)
			radius = Math.max(radius, dome.radius());
		return Dome.burstTicks(radius);
	}

	/** Parte del camino del emisor mas cercano a la cupula. */
	private double depth(long cell) {
		double least = 1;
		for (Dome dome : reach.union())
			least = Math.min(least, Math.sqrt(dome.center().distToLowCornerSqr(BlockPos.getX(cell), BlockPos.getY(cell), BlockPos.getZ(cell))) / dome.radius());
		return least;
	}

	/** Devuelve si ya ha terminado. */
	boolean tick(ServerLevel level) {
		if (age < waves.size()) {
			for (long cell : waves.get(age))
				dry(level, BlockPos.of(cell));
			if (age == waves.size() - 1) {
				for (LongList wave : waves)
					settle(level, wave);
			}
		} else if (age >= waves.size() + SETTLE_TICKS) {
			LongList left = reach == null ? find(level, tunnels) : find(level, reach);
			for (long cell : left)
				dry(level, BlockPos.of(cell));
			settle(level, left);
			return true;
		}
		age++;
		return false;
	}

	private static void dry(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos))
			return;
		BlockState state = level.getBlockState(pos);
		if (isWet(state))
			level.setBlock(pos, state.hasProperty(BlockStateProperties.WATERLOGGED) ? state.setValue(BlockStateProperties.WATERLOGGED, false) : Blocks.AIR.defaultBlockState(), QUIET);
	}

	/** Avisa a lo que hay alrededor de que ya no tiene agua al lado. */
	private static void settle(ServerLevel level, LongList cells) {
		BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
		for (long cell : cells) {
			BlockPos pos = BlockPos.of(cell);
			if (!level.isLoaded(pos))
				continue;
			for (Direction side : Direction.values()) {
				BlockState state = level.getBlockState(next.setWithOffset(pos, side));
				if (!state.isAir() && !state.is(DomeContent.FIELD)) {
					level.getBlockState(pos).updateNeighbourShapes(level, pos, Block.UPDATE_CLIENTS, Block.UPDATE_LIMIT);
					break;
				}
			}
		}
	}

	/** Si tiene agua que se pueda quitar. La del propio campo es la de fuera. */
	private static boolean isWet(BlockState state) {
		return state.getFluidState().is(FluidTags.WATER) && !state.is(DomeContent.FIELD) && (state.hasProperty(BlockStateProperties.WATERLOGGED) || !state.isSolid());
	}

	/** Las posiciones con agua a las que llega la onda. */
	static LongList find(ServerLevel level, DomeReach reach) {
		LongArrayList water = new LongArrayList();
		LongOpenHashSet reached = new LongOpenHashSet(), sheltered = new LongOpenHashSet();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (Dome dome : reach.union()) {
			BlockPos center = dome.center();
			int radius = dome.radius();
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (!level.isLoaded(pos.set(center.getX() + dx, center.getY(), center.getZ() + dz)))
						continue;
					boolean covered = false;
					for (int dy = radius; dy >= -radius; dy--) {
						pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
						if (!dome.contains(pos.getX(), pos.getY(), pos.getZ()))
							continue;
						BlockState state = level.getBlockState(pos);
						covered |= !state.isAir() && !DomeReach.isOpen(level, pos);
						if (!isPassable(level, pos, state) && !isWet(state))
							continue;
						long cell = pos.asLong();
						if (!covered || isUnderField(reach, dome, cell)) {
							if (reached.add(cell) && isWet(state))
								water.add(cell);
						} else {
							sheltered.add(cell);
						}
					}
				}
			}
		}
		sheltered.removeAll(reached);
		seep(level, reached, sheltered, water);
		return water;
	}

	private static boolean isPassable(ServerLevel level, BlockPos pos, BlockState state) {
		return state.isAir() || !state.isCollisionShapeFullBlock(level, pos);
	}

	/** Si al otro lado de esa posicion, visto desde el emisor, hay campo con fuerza. */
	private static boolean isUnderField(DomeReach reach, Dome dome, long cell) {
		double x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell);
		// Donde se juntan dos domos no hay campo: se sigue hasta el borde del otro.
		for (int i = 0; i < reach.union().size(); i++) {
			BlockPos center = dome.center();
			double dx = x - center.getX(), dy = y - center.getY(), dz = z - center.getZ(), length = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (length == 0)
				return true;
			double scale = dome.radius() / length;
			int ex = (int) Math.round(center.getX() + dx * scale), ey = (int) Math.round(center.getY() + dy * scale), ez = (int) Math.round(center.getZ() + dz * scale);
			boolean border = false;
			for (int side = 0; side < 27; side++) {
				long near = BlockPos.asLong(ex + side % 3 - 1, ey + side / 3 % 3 - 1, ez + side / 9 - 1);
				if (reach.holds(near))
					return true;
				border |= reach.isShell(near);
			}
			if (border)
				return false;
			Dome next = null;
			for (Dome other : reach.union()) {
				if (other != dome && other.contains(ex, ey, ez))
					next = other;
			}
			if (next == null)
				return false;
			dome = next;
			x = ex;
			y = ey;
			z = ez;
		}
		return false;
	}

	/** Entra por las aberturas en lo que queda a cubierto, perdiendo fuerza con la distancia. */
	private static void seep(ServerLevel level, LongOpenHashSet reached, LongOpenHashSet sheltered, LongArrayList water) {
		LongOpenHashSet entries = new LongOpenHashSet();
		for (long cell : sheltered) {
			for (Direction side : Direction.values()) {
				if (reached.contains(BlockPos.offset(cell, side))) {
					entries.add(cell);
					break;
				}
			}
		}
		Long2FloatOpenHashMap strength = new Long2FloatOpenHashMap();
		LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
		while (!entries.isEmpty()) {
			LongArrayList opening = DomeReach.takePiece(entries, false);
			float span = DomeReach.span((int) Math.round(Math.sqrt(opening.size())));
			for (long cell : opening) {
				strength.put(cell, span);
				queue.enqueue(cell);
			}
		}
		while (!queue.isEmpty()) {
			long cell = queue.dequeueLong();
			float next = strength.get(cell) - 1;
			if (next <= 0)
				continue;
			for (Direction side : Direction.values()) {
				long other = BlockPos.offset(cell, side);
				if (sheltered.contains(other) && next > strength.get(other)) {
					strength.put(other, next);
					queue.enqueue(other);
				}
			}
		}
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long cell : strength.keySet()) {
			if (isWet(level.getBlockState(pos.set(cell))))
				water.add(cell);
		}
	}
}
