package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import it.unimi.dsi.fastutil.floats.Float2FloatFunction;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeEmitterBlockEntity;
import net.mcreator.fbab.dome.DomeReach;
import net.mcreator.fbab.dome.DomeTunnel;

/**
 * Dibuja los emisores de domo que cierran un tunel: el haz llega al techo, ahi se reparte en corrientes
 * que lo recorren siguiendo las curvas y, donde llega cada una, se abre una pared de luz.
 *
 * El recorrido se calcula una vez, al encenderse o al cambiar el terreno; aqui solo se dibuja.
 */
@Environment(EnvType.CLIENT)
final class TunnelRenderer {
	private static final int RECOMPUTE_TICKS = 10, CHECKS_PER_TICK = 300, REFRESH_TICKS = 4;
	private static final double VIEW_DISTANCE = 160;
	/** Bloques por tick a los que se abre una pared de luz, y a los que la cruza la onda. */
	private static final float OPEN_SPEED = 0.45f, WAVE_SPEED = 0.35f;
	private static final float WAVE_ALPHA = 0.42f, WAVE_LENGTH = 1.3f, FLASH_ALPHA = 0.3f;
	/** Cada cuantos ticks sale una onda del emisor. */
	private static final int WAVE_TICKS = 70;
	/** Distancia de las corrientes al techo, separacion entre sus puntos y hebras de cada una. */
	private static final float HANG = 0.16f, STEP = 0.5f;
	private static final int STRANDS = 2;
	/** Con agua al otro lado, la pared va en su orilla: si no, el agua la taparia. */
	private static final float SHORE = 0.02f;
	/** Veces que se suaviza una pared irregular. */
	private static final int SMOOTHING = 10;
	private static final float BURST_ALPHA = 0.7f;
	private static final int BURST_LENGTH = 5, FULL_BRIGHT = LightSheets.FULL_BRIGHT;

	private static final Map<BlockPos, Site> SITES = new HashMap<>();
	private static final List<Ghost> GHOSTS = new ArrayList<>();
	private static long ticks;
	private static boolean changed;

	/** Un emisor encendido, este o no en un tunel. */
	private static final class Site {
		final BlockPos center;
		final double start;
		DomeTunnel tunnel;
		@Nullable
		DomeBeam beam;
		List<Wall> walls = List.of();
		List<Stream> streams = List.of();
		boolean built;
		@Nullable
		LightSparks.Unrest unrest;
		/** Paredes del tunel, por las que corre el destello. Se buscan al hacer falta. */
		@Nullable
		List<Face> faces;

		Site(BlockPos center, double start) {
			this.center = center;
			this.start = start;
		}

		boolean isTunnel() {
			return tunnel.isValid();
		}

		float opacity(double now) {
			return unrest == null ? 1 : unrest.opacity(now);
		}
	}

	/** Un cuadrado de la pared del tunel, visto desde dentro, y a que distancia del emisor esta cada esquina. */
	private record Face(Vector3f[] corners, float[] distances, Vector3f normal) {
	}

	/** Lo que queda de un tunel apagado, o de una de sus paredes. */
	private record Ghost(BlockPos center, List<Wall> walls, List<Stream> streams, @Nullable DomeBeam beam, double start, double born) {
	}

	/**
	 * Un trozo de una pared de luz, de un bloque. Sus puntos van de 0 a 1 en cada direccion.
	 *
	 * @param u      donde queda dentro de la pared, para que los dibujos sigan de un trozo a otro
	 * @param normal hacia el lado positivo del eje o, en una pared irregular, hacia fuera
	 * @param edges  si en cada lado se acaba la pared: s = 0, s = 1, t = 0, t = 1
	 */
	private record Patch(int u, int v, Vector3f[] corners, Vector3f normal, Vector3f middle, boolean[] edges, boolean mirrored) {
		static Patch of(int u, int v, Vector3f[] corners, Vector3f towards, boolean[] edges) {
			Vector3f normal = new Vector3f(corners[2]).sub(corners[0]).cross(new Vector3f(corners[3]).sub(corners[1]));
			boolean mirrored = normal.dot(towards) < 0;
			if (normal.lengthSquared() < 1e-6f)
				normal.set(towards);
			normal.normalize(mirrored ? -1 : 1);
			Vector3f middle = new Vector3f(corners[0]).add(corners[1]).add(corners[2]).add(corners[3]).mul(0.25f);
			return new Patch(u, v, corners, normal, middle, edges, mirrored);
		}

		boolean isAhead(Vector3f eye) {
			return (eye.x - middle.x) * normal.x + (eye.y - middle.y) * normal.y + (eye.z - middle.z) * normal.z > 0;
		}

		/** Si hay que darle la vuelta para que mire hacia ese lado. */
		boolean isTurned(boolean ahead) {
			return ahead == mirrored;
		}

		/** @param lift lo que se acerca a quien mira */
		Vector3f at(float s, float t, boolean ahead, float lift) {
			float a = (1 - s) * (1 - t), b = s * (1 - t), c = s * t, d = (1 - s) * t, up = ahead ? lift : -lift;
			return new Vector3f(a * corners[0].x + b * corners[1].x + c * corners[2].x + d * corners[3].x + up * normal.x, a * corners[0].y + b * corners[1].y + c * corners[2].y + d * corners[3].y + up * normal.y,
					a * corners[0].z + b * corners[1].z + c * corners[2].z + d * corners[3].z + up * normal.z);
		}
	}

	/** Una pared de luz, recta o irregular. Sus coordenadas son relativas al centro del emisor. */
	private static final class Wall {
		final BlockPos center;
		final LongOpenHashSet all;
		final Direction out;
		final double born;
		final int distance;
		final boolean flat;
		final AABB bounds;
		LongArrayList cells = new LongArrayList();
		List<Patch> patches = List.of();
		boolean wet;
		/** Donde llega la corriente, y lo mas lejos que queda de ahi una esquina. */
		Vector3f origin = new Vector3f();
		float most;
		@Nullable
		Patch middle;

		Wall(BlockPos center, LongOpenHashSet all, Direction out, double born, int distance, boolean flat) {
			this.center = center;
			this.all = all;
			this.out = out;
			this.born = born;
			this.distance = distance;
			this.flat = flat;
			AABB bounds = null;
			for (long cell : all) {
				AABB box = new AABB(BlockPos.of(cell));
				bounds = bounds == null ? box : bounds.minmax(box);
			}
			this.bounds = bounds;
		}

		/** Con agua al otro lado se separa un poco mas, hacia quien mira. */
		float lift() {
			return wet ? SHORE : 0;
		}

		float fromOrigin(Vector3f point) {
			return point.distance(origin);
		}

		Vec3 world(Vector3f point) {
			return Vec3.atCenterOf(center).add(new Vec3(point));
		}
	}

	/** Una corriente: los puntos por los que pasa y a que distancia del emisor esta cada uno. */
	private record Stream(List<Vector3f> points, float[] along, int seed) {
		float length() {
			return along[along.length - 1];
		}
	}

	private TunnelRenderer() {
	}

	static void clear() {
		SITES.clear();
		GHOSTS.clear();
	}

	static void tick() {
		ticks++;
		GHOSTS.removeIf(ghost -> ticks - ghost.start >= LightSheets.DISSOLVE_TICKS);
	}

	/** Mira si un emisor encendido esta en un tunel. Si lo esta, se encarga de el y no hay cupula. */
	static boolean update(ClientLevel level, DomeEmitterBlockEntity emitter, boolean alreadyOn) {
		BlockPos center = emitter.getBlockPos();
		Site site = SITES.get(center);
		if (site == null) {
			site = new Site(center.immutable(), alreadyOn ? -1e6 : ticks);
			SITES.put(site.center, site);
		} else if (site.tunnel.radius() == emitter.radius() && !(site.tunnel.age(level) >= RECOMPUTE_TICKS && site.tunnel.isStale(level, ticks * CHECKS_PER_TICK, CHECKS_PER_TICK))) {
			return site.isTunnel();
		}
		boolean before = site.tunnel != null && site.isTunnel();
		site.tunnel = new DomeTunnel(level, site.center, emitter.radius());
		site.faces = null;
		changed |= before || site.isTunnel();
		return site.isTunnel();
	}

	/** Un emisor que se ha apagado o que ya no esta. */
	static void remove(BlockPos center, boolean animate) {
		Site site = SITES.remove(center);
		if (site == null || !site.isTunnel())
			return;
		changed = true;
		if (animate)
			GHOSTS.add(new Ghost(center, site.walls, site.streams, site.beam, ticks, site.start));
	}

	/** Despues de mirar todos los emisores. */
	static void finishTick(ClientLevel level) {
		if (changed) {
			List<DomeTunnel> tunnels = new ArrayList<>();
			for (Site site : SITES.values()) {
				if (site.isTunnel())
					tunnels.add(site.tunnel);
			}
			Long2ByteMap cells = DomeTunnel.capCells(tunnels);
			for (Site site : SITES.values())
				build(level, site, tunnels, cells);
			changed = false;
		}
		for (Site site : SITES.values()) {
			site.unrest = LightSparks.unsteady().get(site.center);
			if (ticks % REFRESH_TICKS == 0) {
				for (Wall wall : site.walls)
					refresh(level, site, wall);
			}
		}
	}

	private static void build(ClientLevel level, Site site, List<DomeTunnel> tunnels, Long2ByteMap joint) {
		List<Wall> old = new ArrayList<>(site.walls), walls = new ArrayList<>();
		List<Stream> streams = new ArrayList<>();
		LongOpenHashSet drawn = new LongOpenHashSet();
		for (DomeTunnel.Cap cap : site.isTunnel() ? site.tunnel.caps() : List.<DomeTunnel.Cap>of()) {
			LongOpenHashSet cells = new LongOpenHashSet();
			for (long cell : cap.cells()) {
				if (joint.containsKey(cell) && isNearest(site.tunnel, tunnels, cell))
					cells.add(cell);
			}
			Wall wall = null;
			for (Wall other : old) {
				if (other.out == cap.out() && other.flat == cap.flat() && other.all.equals(cells))
					wall = other;
			}
			if (wall == null)
				wall = new Wall(site.center, cells, cap.out(), site.built ? ticks : site.start + site.tunnel.arrival(cap), cap.distance(), cap.flat());
			old.remove(wall);
			refresh(level, site, wall);
			if (!cells.isEmpty())
				walls.add(wall);
			// Hacia otro emisor del mismo tunel tambien corre la energia, aunque ahi no haya pared.
			Stream stream = stream(site, cap, wall, drawn);
			if (stream != null)
				streams.add(stream);
		}
		site.walls = walls;
		site.streams = streams;
		float height = site.isTunnel() ? site.tunnel.ceiling() + 0.5f : 0;
		site.beam = height < 1 ? null : new DomeBeam(height);
		site.built = site.isTunnel();
		if (!old.isEmpty())
			GHOSTS.add(new Ghost(site.center, old, List.of(), null, ticks, site.start));
	}

	/** Si dos emisores cierran por el mismo sitio, la pared es del mas cercano. */
	private static boolean isNearest(DomeTunnel own, List<DomeTunnel> tunnels, long cell) {
		int distance = own.inside().get(cell);
		for (DomeTunnel other : tunnels) {
			if (other == own || !other.inside().containsKey(cell))
				continue;
			int next = other.inside().get(cell);
			if (distance < 0 || next < distance || next == distance && other.center().compareTo(own.center()) < 0)
				return false;
		}
		return true;
	}

	/** Las posiciones de una pared que tienen campo, o que lo tendran al cerrarse, y aquellas por las que la cruza un haz de energia. */
	private static void refresh(ClientLevel level, Site site, Wall wall) {
		LongArrayList cells = new LongArrayList();
		boolean wet = false;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long cell : wall.all) {
			BlockState state = level.getBlockState(pos.set(cell));
			if (!state.is(DomeContent.FIELD) && !DomeReach.canHold(state) && !DomeReach.isBeam(state))
				continue;
			cells.add(cell);
			wet |= !state.getFluidState().isEmpty();
		}
		if (wall.cells.equals(cells) && wall.wet == wet)
			return;
		wall.cells = cells;
		wall.wet = wet;
		wall.patches = wall.flat ? flat(wall) : curtain(wall, site.tunnel);
		if (wall.patches.isEmpty())
			return;
		Vector3f mean = new Vector3f();
		for (Patch patch : wall.patches)
			mean.add(patch.middle);
		mean.div(wall.patches.size());
		float least = Float.MAX_VALUE, highest = -Float.MAX_VALUE;
		for (Patch patch : wall.patches) {
			float away = patch.middle.distanceSquared(mean);
			if (away < least) {
				least = away;
				wall.middle = patch;
			}
			// En una pared recta, el punto mas alto del medio; en una irregular, uno alto que no quede muy a un lado.
			float height = patch.middle.y - (float) Math.hypot(patch.middle.x - mean.x, patch.middle.z - mean.z);
			if (!wall.flat && height > highest) {
				highest = height;
				wall.origin = patch.middle;
			}
		}
		if (wall.flat) {
			wall.origin = new Vector3f(mean);
			if (wall.out.getAxis() != Direction.Axis.Y) {
				for (Patch patch : wall.patches)
					wall.origin.y = Math.max(wall.origin.y, patch.middle.y + 0.5f - HANG);
			}
		}
		wall.most = 0;
		for (Patch patch : wall.patches) {
			for (Vector3f corner : patch.corners)
				wall.most = Math.max(wall.most, wall.fromOrigin(corner));
		}
	}

	/** Las esquinas de la cara de una posicion que da a ese lado, o las del plano de en medio si shift es 0. */
	private static Vector3f[] corners(BlockPos center, long cell, Direction.Axis axis, float shift) {
		float x = BlockPos.getX(cell) - center.getX(), y = BlockPos.getY(cell) - center.getY(), z = BlockPos.getZ(cell) - center.getZ();
		Vector3f[] corners = new Vector3f[4];
		for (int i = 0; i < 4; i++) {
			float s = i == 1 || i == 2 ? 0.5f : -0.5f, t = i >= 2 ? 0.5f : -0.5f;
			corners[i] = switch (axis) {
				case X -> new Vector3f(x + shift, y + t, z + s);
				case Y -> new Vector3f(x + s, y + shift, z + t);
				case Z -> new Vector3f(x + s, y + t, z + shift);
			};
		}
		return corners;
	}

	private static int cellU(BlockPos center, long cell, Direction.Axis axis) {
		return axis == Direction.Axis.X ? BlockPos.getZ(cell) - center.getZ() : BlockPos.getX(cell) - center.getX();
	}

	private static int cellV(BlockPos center, long cell, Direction.Axis axis) {
		return axis == Direction.Axis.Y ? BlockPos.getZ(cell) - center.getZ() : BlockPos.getY(cell) - center.getY();
	}

	private static List<Patch> flat(Wall wall) {
		List<Patch> patches = new ArrayList<>();
		Direction.Axis axis = wall.out.getAxis();
		Direction u = axis == Direction.Axis.X ? Direction.SOUTH : Direction.EAST, v = axis == Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
		for (long cell : wall.cells) {
			boolean[] edges = {!wall.all.contains(BlockPos.offset(cell, u.getOpposite())), !wall.all.contains(BlockPos.offset(cell, u)), !wall.all.contains(BlockPos.offset(cell, v.getOpposite())), !wall.all.contains(BlockPos.offset(cell, v))};
			Vector3f positive = Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE).step();
			patches.add(Patch.of(cellU(wall.center, cell, axis), cellV(wall.center, cell, axis), corners(wall.center, cell, axis, wall.wet ? -0.5f * wall.out.getAxisDirection().getStep() : 0), positive, edges));
		}
		return patches;
	}

	/** Un punto de la malla de una pared irregular. */
	private static final class Knot {
		final Vector3f at, push = new Vector3f();
		final Set<Knot> near = new LinkedHashSet<>();
		boolean edge;

		Knot(Vector3f at) {
			this.at = at;
		}
	}

	private record Side(Knot[] knots, long cell, Direction out) {
	}

	/**
	 * La malla de una pared irregular: las caras que separan el interior del cierre, llevadas al medio
	 * de sus bloques y suavizadas, para que parezca una cortina y no una escalera. El borde no se mueve:
	 * es el que toca la roca. Con agua al otro lado tampoco se suaviza, porque el agua la taparia.
	 */
	private static List<Patch> curtain(Wall wall, DomeTunnel tunnel) {
		Map<Vector3f, Knot> knots = new HashMap<>();
		List<Side> sides = new ArrayList<>();
		Map<Set<Knot>, Integer> uses = new HashMap<>();
		for (long cell : wall.all) {
			for (Direction out : Direction.values()) {
				if (!tunnel.isInterior(BlockPos.offset(cell, out.getOpposite())))
					continue;
				Vector3f[] corners = corners(wall.center, cell, out.getAxis(), -0.5f * out.getAxisDirection().getStep());
				Knot[] four = new Knot[4];
				for (int i = 0; i < 4; i++) {
					four[i] = knots.computeIfAbsent(corners[i], at -> new Knot(new Vector3f(at)));
					four[i].push.add(out.step());
				}
				for (int i = 0; i < 4; i++) {
					four[i].near.add(four[(i + 1) % 4]);
					four[(i + 1) % 4].near.add(four[i]);
					uses.merge(Set.of(four[i], four[(i + 1) % 4]), 1, Integer::sum);
				}
				sides.add(new Side(four, cell, out));
			}
		}
		uses.forEach((ends, count) -> {
			if (count == 1)
				ends.forEach(knot -> knot.edge = true);
		});
		if (!wall.wet) {
			for (Knot knot : knots.values())
				knot.at.add(Math.clamp(knot.push.x, -1, 1) / 2, Math.clamp(knot.push.y, -1, 1) / 2, Math.clamp(knot.push.z, -1, 1) / 2);
			for (int round = 0; round < SMOOTHING; round++) {
				Map<Knot, Vector3f> next = new HashMap<>();
				for (Knot knot : knots.values()) {
					if (knot.edge)
						continue;
					Vector3f mean = new Vector3f();
					for (Knot other : knot.near)
						mean.add(other.at);
					next.put(knot, mean.div(knot.near.size()).lerp(knot.at, 0.4f));
				}
				next.forEach((knot, at) -> knot.at.set(at));
			}
		}
		LongOpenHashSet held = new LongOpenHashSet(wall.cells);
		List<Patch> patches = new ArrayList<>();
		for (Side side : sides) {
			if (!held.contains(side.cell))
				continue;
			Knot[] four = side.knots;
			boolean[] edges = {uses.get(Set.of(four[3], four[0])) == 1, uses.get(Set.of(four[1], four[2])) == 1, uses.get(Set.of(four[0], four[1])) == 1, uses.get(Set.of(four[2], four[3])) == 1};
			Vector3f[] corners = {four[0].at, four[1].at, four[2].at, four[3].at};
			patches.add(Patch.of(cellU(wall.center, side.cell, side.out.getAxis()), cellV(wall.center, side.cell, side.out.getAxis()), corners, side.out.step(), edges));
		}
		return patches;
	}

	/** Sigue el camino mas corto hasta un cierre, pegado al techo y por el medio. Lo que comparte con otra corriente no lo repite. */
	@Nullable
	private static Stream stream(Site site, DomeTunnel.Cap cap, Wall wall, LongOpenHashSet drawn) {
		DomeTunnel tunnel = site.tunnel;
		long end = Long.MIN_VALUE;
		for (long cell : cap.cells()) {
			if (tunnel.inside().get(cell) == cap.distance())
				end = cell;
		}
		if (end == Long.MIN_VALUE)
			return null;
		LongArrayList cells = new LongArrayList();
		for (long cell = end;; cell = tunnel.towardsCenter(cell)) {
			cells.add(0, cell);
			if (cell == tunnel.towardsCenter(cell))
				break;
		}
		int shared = 0;
		while (shared < cells.size() - 1 && !drawn.add(cells.getLong(shared)))
			shared++;
		for (long cell : cells)
			drawn.add(cell);
		List<Vector3f> points = new ArrayList<>();
		points.add(new Vector3f(0, tunnel.ceiling() + 0.5f - HANG, 0));
		for (int i = 1; i < cells.size() - 1; i++)
			points.add(underRoof(tunnel, cells.getLong(i)));
		points.add(wall.patches.isEmpty() ? underRoof(tunnel, end) : new Vector3f(wall.origin).sub(wall.out.step().mul(SHORE + wall.lift())));
		// Se suaviza para que las curvas no tengan esquinas.
		for (int round = 0; round < 3; round++) {
			List<Vector3f> smooth = new ArrayList<>(points);
			for (int i = 1; i < points.size() - 1; i++)
				smooth.set(i, new Vector3f(points.get(i - 1)).add(points.get(i + 1)).mul(0.25f).add(new Vector3f(points.get(i)).mul(0.5f)));
			points = smooth;
		}
		// Empieza un poco antes de separarse de la otra.
		return resample(points, Math.max(0, shared - 1), (int) end ^ 7919 * cells.size());
	}

	/** El punto del techo que hay sobre una posicion, en medio del tunel. */
	private static Vector3f underRoof(DomeTunnel tunnel, long cell) {
		while (tunnel.isInterior(BlockPos.offset(cell, Direction.UP)))
			cell = BlockPos.offset(cell, Direction.UP);
		BlockPos center = tunnel.center();
		float x = BlockPos.getX(cell) - center.getX(), z = BlockPos.getZ(cell) - center.getZ();
		int west = run(tunnel, cell, Direction.WEST), east = run(tunnel, cell, Direction.EAST), north = run(tunnel, cell, Direction.NORTH), south = run(tunnel, cell, Direction.SOUTH);
		if (west + east <= north + south) {
			x += (east - west) / 2f;
		} else {
			z += (south - north) / 2f;
		}
		return new Vector3f(x, BlockPos.getY(cell) - center.getY() + 0.5f - HANG, z);
	}

	private static int run(DomeTunnel tunnel, long cell, Direction way) {
		int run = 0;
		while (run < 9 && tunnel.inside().containsKey(cell = BlockPos.offset(cell, way)))
			run++;
		return run;
	}

	@Nullable
	private static Stream resample(List<Vector3f> points, int from, int seed) {
		List<Vector3f> result = new ArrayList<>();
		List<Float> along = new ArrayList<>();
		float distance = 0, next = 0;
		for (int i = 0; i + 1 < points.size(); i++) {
			Vector3f a = points.get(i), b = points.get(i + 1);
			float length = a.distance(b);
			while (next <= distance + length && length > 0) {
				if (i >= from) {
					result.add(new Vector3f(a).lerp(b, (next - distance) / length));
					along.add(next);
				}
				next += STEP;
			}
			distance += length;
		}
		if (distance - (next - STEP) > 0.05f || result.isEmpty()) {
			result.add(points.getLast());
			along.add(distance);
		}
		if (result.size() < 2)
			return null;
		float[] array = new float[along.size()];
		for (int i = 0; i < array.length; i++)
			array[i] = along.get(i);
		return new Stream(result, array, seed);
	}

	/** Si entre esos dos puntos hay alguna pared de luz. */
	static boolean separates(Vec3 eye, Vec3 target) {
		for (Site site : SITES.values()) {
			for (Wall wall : site.walls) {
				if (ticks < wall.born || wall.bounds == null || !wall.bounds.contains(eye) && wall.bounds.clip(eye, target).isEmpty())
					continue;
				int steps = (int) Math.min(800, eye.distanceTo(target) * 5) + 1;
				for (int i = 0; i <= steps; i++) {
					if (wall.all.contains(BlockPos.containing(eye.lerp(target, i / (double) steps)).asLong()) && isAcross(wall, eye, target))
						return true;
				}
			}
		}
		return false;
	}

	/** Si los dos puntos quedan a lados distintos de una pared recta. En una irregular basta con cruzar sus bloques. */
	private static boolean isAcross(Wall wall, Vec3 eye, Vec3 target) {
		if (!wall.flat || wall.middle == null)
			return true;
		Vec3 center = Vec3.atCenterOf(wall.center);
		return wall.middle.isAhead(eye.subtract(center).toVector3f()) != wall.middle.isAhead(target.subtract(center).toVector3f());
	}

	/** Si hay algo translucido entre los ojos y ese punto: una pared de luz, un domo o la superficie del agua. */
	private static boolean isVeiled(ClientLevel level, Vec3 eye, Vec3 target) {
		if (LightSheets.isVeiled(level, eye, target, null))
			return true;
		boolean wet = !level.getFluidState(BlockPos.containing(eye)).isEmpty();
		int steps = Math.min(64, (int) eye.distanceTo(target));
		for (int i = 1; i < steps; i++) {
			if (level.getFluidState(BlockPos.containing(eye.lerp(target, i / (double) steps))).isEmpty() == wet)
				return true;
		}
		return false;
	}

	private static boolean isVeiled(ClientLevel level, Vec3 camera, Wall wall, Vector3f eye) {
		return isVeiled(level, camera, wall.world(wall.middle.at(0.5f, 0.5f, wall.middle.isAhead(eye), 0.2f + wall.lift())));
	}

	static void render(LevelSubmitContext context, ClientLevel level, float partial, Vec3 camera) {
		double now = ticks + partial;
		for (Site site : SITES.values()) {
			if (!site.isTunnel() || site.center.distToCenterSqr(camera) > VIEW_DISTANCE * VIEW_DISTANCE)
				continue;
			PoseStack pose = context.poseStack();
			pose.pushPose();
			Vector3f eye = moveTo(pose, site.center, camera);
			float opacity = site.opacity(now), steady = site.unrest == null ? 1 : 0.45f + 0.55f * site.unrest.opacity(now + 500);
			energy(context, level, pose, site.center, site.beam, site.streams, eye, camera, now, site.start, steady, site.unrest, true);
			for (Wall wall : site.walls)
				wall(context, level, pose, site, wall, eye, camera, now, opacity);
			double burst = DomeHeat.burstAge(site.center, partial);
			if (burst >= 0)
				burst(context, level, pose, site, eye, camera, burst);
			pose.popPose();
			// Deslumbra a quien este dentro: va pegado a los ojos.
			int distance = burst < 0 ? -1 : site.tunnel.inside().get(BlockPos.containing(camera).asLong());
			if (distance >= 0)
				DomeRenderer.renderDazzle(context, site.tunnel.radius(), burst, distance / (float) site.tunnel.radius(), flash());
		}
		for (Ghost ghost : GHOSTS)
			dissolve(context, level, ghost, now, camera);
	}

	private static Vector3f moveTo(PoseStack pose, BlockPos center, Vec3 camera) {
		Vec3 at = Vec3.atCenterOf(center).subtract(camera);
		pose.translate(at.x, at.y, at.z);
		return new Vector3f((float) -at.x, (float) -at.y, (float) -at.z);
	}

	/** Lo lejos que esta del emisor la onda que sale de el cada cierto tiempo, a lo largo de una corriente. */
	private static float wave(double now, double start) {
		return (float) (Math.floorMod((long) Math.floor(now - Math.max(start, 0)), (long) WAVE_TICKS) + Mth.frac(now - Math.max(start, 0))) * DomeTunnel.STREAM_SPEED;
	}

	/** El haz hasta el techo y las corrientes que salen de el. */
	private static void energy(LevelSubmitContext context, ClientLevel level, PoseStack pose, BlockPos center, @Nullable DomeBeam beam, List<Stream> streams, Vector3f eye, Vec3 camera, double now, double start, float strength,
			@Nullable LightSparks.Unrest unrest, boolean waves) {
		double age = now - start;
		float height = beam == null ? 0 : beam.length;
		float wave = waves ? wave(now, start) : -100;
		if (beam != null) {
			float grown = (float) Math.min(1, age / (3 + height / 2));
			boolean clear = !isVeiled(level, camera, Vec3.atCenterOf(center).add(0, Math.max(0.6, height * 0.6), 0));
			beam.submit(context, pose, eye, height * grown, strength, wave < height ? wave : -1, now, grown < 1 ? 1 : 0, clear);
			if (!clear && strength > 0)
				beam.submitDepth(context, pose, eye, height * grown, strength);
			if (unrest != null)
				beam.submitBolts(context, pose, eye, unrest, now, clear);
		}
		float front = (float) (age - 3 - height / 2) * DomeTunnel.STREAM_SPEED;
		if (front <= 0)
			return;
		for (Stream stream : streams) {
			Vector3f nearest = stream.points.getFirst();
			for (Vector3f point : stream.points)
				nearest = point.distanceSquared(eye) < nearest.distanceSquared(eye) ? point : nearest;
			boolean clear = !isVeiled(level, camera, Vec3.atCenterOf(center).add(nearest.x, nearest.y - 0.1, nearest.z));
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), clear ? 3 : -1, clear, (p, buffer) -> {
				for (int strand = 0; strand < STRANDS; strand++)
					strand(p, buffer, stream, strand, eye, front, wave - height, strength, unrest == null ? 0 : 0.5f + unrest.amount(), now, false);
			});
			if (!clear) {
				LightSheets.submitDepth(context, pose, (p, buffer) -> {
					for (int strand = 0; strand < STRANDS; strand++)
						strand(p, buffer, stream, strand, eye, front, wave - height, strength, unrest == null ? 0 : 0.5f + unrest.amount(), now, true);
				});
			}
		}
	}

	private static void strand(PoseStack.Pose pose, VertexConsumer buffer, Stream stream, int strand, Vector3f eye, float front, float wave, float strength, float wild, double now, boolean depth) {
		int seed = stream.seed + strand * 104729, last = stream.points.size() - 1;
		Vector3f before = null;
		float lightBefore = 0;
		for (int i = 0; i <= last; i++) {
			float along = stream.along[i];
			if (along > front + STEP)
				break;
			// Las dos hebras se trenzan, y chisporrotean un poco. Los extremos no se mueven.
			Vector3f here = stream.points.get(i), way = new Vector3f(stream.points.get(Math.min(last, i + 1))).sub(stream.points.get(Math.max(0, i - 1)));
			Vector3f side = new Vector3f(-way.z, 0, way.x);
			side = side.lengthSquared() < 1e-4f ? new Vector3f(1, 0, 0) : side.normalize();
			float loose = Math.min(1, Math.min(along * 0.7f, (stream.length() - along) * 0.7f));
			float twist = Mth.sin((float) (now * 0.09 % Mth.TWO_PI) - along * 0.8f + strand * Mth.PI);
			Vector3f noise = DomeArcs.crackle(seed, i, now).mul(0.3f + 0.7f * wild);
			// Solo hacia abajo: por arriba esta el techo.
			Vector3f point = new Vector3f(here).add(side.mul(0.17f * twist * loose)).add(noise.x * loose, (Math.min(0, noise.y) - 0.05f) * loose, noise.z * loose);
			float tip = Math.clamp((front - along) / STEP, 0, 1), lit = Math.max(0, 1 - (front - along) / LightSheets.GLOW_LENGTH) * (front < stream.length() + LightSheets.GLOW_LENGTH ? 1 : 0);
			float pulse = Math.max(0, 1 - Math.abs(along - wave) / 2);
			float light = tip * strength * Math.min(1.4f, 0.6f + 0.2f * Mth.sin((float) (now * 0.3 % Mth.TWO_PI) - along * 1.1f + strand) + 0.7f * Math.max(pulse, lit));
			if (before != null && light + lightBefore > 0) {
				float width = 0.17f + 0.1f * pulse, core = 0.026f + 0.02f * pulse;
				if (!depth)
					DomeArcs.ribbon(pose, buffer, eye, before, point, width, width, Math.min(1, 0.36f * lightBefore), Math.min(1, 0.36f * light), true, false);
				DomeArcs.ribbon(pose, buffer, eye, before, point, core, core, depth ? 1 : Math.min(1, 0.9f * lightBefore), depth ? 1 : Math.min(1, 0.9f * light), false, true);
			}
			before = point;
			lightBefore = light;
		}
	}

	@FunctionalInterface
	private interface Light {
		float at(Vector3f point);
	}

	private static void wall(LevelSubmitContext context, ClientLevel level, PoseStack pose, Site site, Wall wall, Vector3f eye, Vec3 camera, double now, float opacity) {
		float front = (float) (now - wall.born) * OPEN_SPEED;
		if (front <= 0 || wall.patches.isEmpty())
			return;
		boolean clear = !isVeiled(level, camera, wall, eye), open = front >= wall.most + 1;
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		LightSheets.submitSurface(context, pose, clear, (p, buffer) -> {
			for (Patch patch : wall.patches)
				surface(p, buffer, sprite, wall, patch, eye, open ? 1 : 4, open ? point -> opacity : point -> Math.clamp((front - wall.fromOrigin(point)) / 0.8f, 0, 1));
		});
		float settled = (front - wall.most - 1) / OPEN_SPEED, flash = open ? (float) Math.max(0, 1 - settled / LightSheets.FLASH_TICKS) * FLASH_ALPHA : 0;
		float height = site.beam == null ? 0 : site.beam.length;
		float wave = (wave(now, site.start) - height - wall.distance) / DomeTunnel.STREAM_SPEED * WAVE_SPEED;
		boolean waving = open && wave > -WAVE_LENGTH && wave < wall.most + WAVE_LENGTH;
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear, (p, buffer) -> {
			if (!open || waving || flash > 0) {
				for (Patch patch : wall.patches)
					glow(p, buffer, wall, patch, eye, 4, point -> {
						float distance = wall.fromOrigin(point);
						if (!open)
							return LightSheets.GLOW_ALPHA * Math.clamp((front - distance) / 0.4f, 0, 1) * Math.clamp(1 - (front - distance) / LightSheets.GLOW_LENGTH, 0, 1);
						return Math.max(flash, opacity * WAVE_ALPHA * Math.max(0, 1 - Math.abs(distance - wave) / WAVE_LENGTH));
					});
			}
			for (Patch patch : wall.patches)
				rim(p, buffer, wall, patch, patch.isAhead(eye), front, opacity, now);
		});
	}

	/** El borde blanco que ondula donde la luz toca las paredes del tunel. */
	private static void rim(PoseStack.Pose pose, VertexConsumer buffer, Wall wall, Patch patch, boolean ahead, float front, float opacity, double now) {
		float lift = 0.006f + wall.lift();
		for (int side = 0; side < 4; side++) {
			if (!patch.edges[side])
				continue;
			boolean acrossU = side < 2;
			int way = side % 2 == 0 ? -1 : 1, base = acrossU ? patch.v : patch.u;
			float edge = side % 2;
			for (int i = 0; i < 4; i++) {
				float t0 = i / 4f, t1 = t0 + 0.25f, w0 = edge - way * ripple(base - 0.5f + t0 + side * 3, now), w1 = edge - way * ripple(base - 0.5f + t1 + side * 3, now);
				Vector3f a = acrossU ? patch.at(edge, t0, ahead, lift) : patch.at(t0, edge, ahead, lift), b = acrossU ? patch.at(edge, t1, ahead, lift) : patch.at(t1, edge, ahead, lift);
				float alpha = 0.5f * opacity * Math.clamp((front - wall.fromOrigin(a)) / 0.8f, 0, 1);
				if (alpha <= 0)
					continue;
				Vector3f c = acrossU ? patch.at(w1, t1, ahead, lift) : patch.at(t1, w1, ahead, lift), d = acrossU ? patch.at(w0, t0, ahead, lift) : patch.at(t0, w0, ahead, lift);
				// El giro depende del lado del cuadrado en que esta la tira.
				if (patch.isTurned(ahead) != (acrossU == way > 0)) {
					glowing(pose, buffer, a, alpha, b, alpha, c, 0, d, 0);
				} else {
					glowing(pose, buffer, d, 0, c, 0, b, alpha, a, alpha);
				}
			}
		}
	}

	private static float ripple(float at, double now) {
		return 0.3f + 0.09f * Mth.sin((float) (now * 0.13 % Mth.TWO_PI) + at * 2.3f) + 0.06f * Mth.sin((float) (now * 0.21 % Mth.TWO_PI) - at * 4.1f);
	}

	private static void surface(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, Wall wall, Patch patch, Vector3f eye, int pieces, Light light) {
		squares(patch, patch.isAhead(eye), wall.lift(), pieces, light, (at, alpha, s, t) -> {
			float fog = DomeRenderer.clearOfFog(pose, new DomeMesh.Vertex(at.x, at.y, at.z, 0, 0));
			buffer.addVertex(pose, at.x, at.y, at.z).setColor(DomeRenderer.SHADE, DomeRenderer.SHADE, DomeRenderer.SHADE, Math.round(255 * alpha * LightLook.alpha() * fog)).setUv(sprite.getU(s), sprite.getV(t)).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
		});
	}

	private static void glow(PoseStack.Pose pose, VertexConsumer buffer, Wall wall, Patch patch, Vector3f eye, int pieces, Light light) {
		squares(patch, patch.isAhead(eye), 0.004f + wall.lift(), pieces, light,
				(at, alpha, s, t) -> LightSheets.glowing(buffer.addVertex(pose, at.x, at.y, at.z), pose, alpha * DomeRenderer.clearOfFog(pose, new DomeMesh.Vertex(at.x, at.y, at.z, 0, 0))));
	}

	@FunctionalInterface
	private interface Corner {
		void draw(Vector3f at, float alpha, float s, float t);
	}

	/** Divide un trozo de la pared en cuadrados, mirando a quien la ve. */
	private static void squares(Patch patch, boolean ahead, float lift, int pieces, Light light, Corner corner) {
		boolean turned = patch.isTurned(ahead);
		float[] alpha = new float[4], s = new float[4], t = new float[4];
		Vector3f[] at = new Vector3f[4];
		for (int i = 0; i < pieces * pieces; i++) {
			float sum = 0;
			for (int c = 0; c < 4; c++) {
				s[c] = (i % pieces + (c == 1 || c == 2 ? 1 : 0)) / (float) pieces;
				t[c] = (i / pieces + (c >= 2 ? 1 : 0)) / (float) pieces;
				at[c] = patch.at(s[c], t[c], ahead, lift);
				sum += alpha[c] = light.at(at[c]);
			}
			for (int n = 0; n < 4 && sum > 0; n++) {
				int c = turned ? 3 - n : n;
				corner.draw(at[c], alpha[c], s[c], t[c]);
			}
		}
	}

	private static void glowing(PoseStack.Pose pose, VertexConsumer buffer, Vector3f a, float alphaA, Vector3f b, float alphaB, Vector3f c, float alphaC, Vector3f d, float alphaD) {
		LightSheets.glowing(buffer.addVertex(pose, a.x, a.y, a.z), pose, alphaA);
		LightSheets.glowing(buffer.addVertex(pose, b.x, b.y, b.z), pose, alphaB);
		LightSheets.glowing(buffer.addVertex(pose, c.x, c.y, c.z), pose, alphaC);
		LightSheets.glowing(buffer.addVertex(pose, d.x, d.y, d.z), pose, alphaD);
	}

	private static void dissolve(LevelSubmitContext context, ClientLevel level, Ghost ghost, double now, Vec3 camera) {
		float age = (float) Math.clamp((now - ghost.start) / LightSheets.DISSOLVE_TICKS, 0, 1), gone = LightSheets.DISSOLVE_START + (1 - LightSheets.DISSOLVE_START) * age;
		if (gone >= 1)
			return;
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, ghost.center, camera);
		energy(context, level, pose, ghost.center, ghost.beam, ghost.streams, eye, camera, now, ghost.born, 1 - age, null, false);
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		float opacity = 1 - 0.5f * age;
		for (Wall wall : ghost.walls) {
			// Si aun no se habia abierto del todo, solo se deshace lo que habia.
			float front = (float) (ghost.start - wall.born) * OPEN_SPEED;
			if (front <= 0 || wall.patches.isEmpty())
				continue;
			boolean clear = !isVeiled(level, camera, wall, eye);
			int step = wall.world(wall.origin).distanceToSqr(camera) < 81 ? 1 : 2;
			LightSheets.submitSurface(context, pose, clear, (p, buffer) -> scan(wall, front, step, gone, 2, eye, 0,
					(at, s, t) -> buffer.addVertex(p, at.x, at.y, at.z).setColor(DomeRenderer.SHADE, DomeRenderer.SHADE, DomeRenderer.SHADE, Math.round(255 * opacity * LightLook.alpha())).setUv(sprite.getU(s), sprite.getV(t)).setOverlay(OverlayTexture.NO_OVERLAY)
							.setLight(FULL_BRIGHT).setNormal(p, 0, 1, 0)));
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear,
					(p, buffer) -> scan(wall, front, step, gone, gone + LightSheets.DISSOLVE_EDGE, eye, 0.004f, (at, s, t) -> LightSheets.glowing(buffer.addVertex(p, at.x, at.y, at.z), p, LightSheets.GLOW_ALPHA)));
		}
		pose.popPose();
	}

	@FunctionalInterface
	private interface Pixel {
		void draw(Vector3f at, float s, float t);
	}

	/** Los pixeles de una pared que desaparecen entre min y max, uniendo los seguidos de cada fila. */
	private static void scan(Wall wall, float front, int step, float min, float max, Vector3f eye, float lift, Pixel action) {
		for (Patch patch : wall.patches) {
			boolean ahead = patch.isAhead(eye), turned = patch.isTurned(ahead);
			for (int row = 0; row < 16; row += step) {
				int begin = -1;
				for (int column = 0; column <= 16; column += step) {
					boolean draw = false;
					if (column < 16) {
						float order = DissolvePattern.at(patch.u * 16 + column + step / 2, patch.v * 16 + row + step / 2);
						draw = order >= min && order < max && wall.fromOrigin(patch.at(column / 16f, row / 16f, ahead, 0)) < front;
					}
					if (draw && begin < 0) {
						begin = column;
					} else if (!draw && begin >= 0) {
						for (int n = 0; n < 4; n++) {
							int c = turned ? 3 - n : n;
							float s = (c == 1 || c == 2 ? column : begin) / 16f, t = (c >= 2 ? row + step : row) / 16f;
							action.draw(patch.at(s, t, ahead, lift + wall.lift()), s, t);
						}
						begin = -1;
					}
				}
			}
		}
	}

	private static float flash() {
		return Minecraft.getInstance().options.hideLightningFlash().get() ? 0.15f : BURST_ALPHA;
	}

	/** El destello que evapora el agua: una onda de luz que corre por las paredes del tunel y enciende sus cierres. */
	private static void burst(LevelSubmitContext context, ClientLevel level, PoseStack pose, Site site, Vector3f eye, Vec3 camera, double age) {
		int radius = site.tunnel.radius(), ticks = DomeHeat.burstTicks(radius);
		float most = flash();
		if (age < ticks) {
			if (site.faces == null)
				site.faces = faces(site.tunnel);
			float reach = (float) (age / ticks) * radius;
			boolean clear = !isVeiled(level, camera, Vec3.atCenterOf(site.center).add(0, 0.7, 0));
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), clear ? 2 : -1, clear, (p, buffer) -> {
				float[] alpha = new float[4];
				for (Face face : site.faces) {
					float sum = 0;
					for (int i = 0; i < 4; i++) {
						float behind = reach - face.distances[i];
						sum += alpha[i] = most * (behind < 0 ? Math.max(0, 1 + behind) : Mth.square(Math.max(0, 1 - behind / BURST_LENGTH)));
					}
					if (sum <= 0)
						continue;
					// Un tunel de cristal tambien se ve desde fuera.
					boolean seen = new Vector3f(eye).sub(face.corners[0]).dot(face.normal) > 0;
					int[] order = seen ? new int[]{0, 1, 2, 3} : new int[]{3, 2, 1, 0};
					glowing(p, buffer, face.corners[order[0]], alpha[order[0]], face.corners[order[1]], alpha[order[1]], face.corners[order[2]], alpha[order[2]], face.corners[order[3]], alpha[order[3]]);
				}
			});
		}
		for (Wall wall : site.walls) {
			double since = age - ticks * (double) wall.distance / radius;
			float alpha = most * (float) Math.max(0, 1 - since / DomeHeat.AFTERGLOW_TICKS);
			if (since <= 0 || alpha <= 0 || wall.patches.isEmpty())
				continue;
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 2, !isVeiled(level, camera, wall, eye), (p, buffer) -> {
				for (Patch patch : wall.patches)
					glow(p, buffer, wall, patch, eye, 1, point -> alpha);
			});
		}
	}

	/** Las paredes, el suelo y el techo del tunel. */
	private static List<Face> faces(DomeTunnel tunnel) {
		List<Face> faces = new ArrayList<>();
		BlockPos center = tunnel.center();
		for (long cell : tunnel.inside().keySet()) {
			if (!tunnel.isInterior(cell))
				continue;
			for (Direction way : Direction.values()) {
				if (tunnel.inside().containsKey(BlockPos.offset(cell, way)))
					continue;
				Vector3f normal = way.getOpposite().step(), side = (way.getAxis() == Direction.Axis.Y ? Direction.EAST : Direction.UP).step(), along = new Vector3f(normal).cross(side);
				Vector3f middle = new Vector3f(BlockPos.getX(cell) - center.getX(), BlockPos.getY(cell) - center.getY(), BlockPos.getZ(cell) - center.getZ()).sub(new Vector3f(normal).mul(0.49f));
				Vector3f[] corners = new Vector3f[4];
				float[] distances = new float[4];
				for (int i = 0; i < 4; i++) {
					corners[i] = new Vector3f(middle).add(new Vector3f(side).mul(i == 0 || i == 3 ? -0.5f : 0.5f)).add(new Vector3f(along).mul(i < 2 ? -0.5f : 0.5f));
					distances[i] = distanceAt(tunnel, corners[i]);
				}
				faces.add(new Face(corners, distances, normal));
			}
		}
		return faces;
	}

	/** Media de las posiciones del tunel que tocan esa esquina, para que la onda no avance a saltos. */
	private static float distanceAt(DomeTunnel tunnel, Vector3f corner) {
		int sum = 0, count = 0;
		for (int i = 0; i < 8; i++) {
			long cell = BlockPos.asLong(tunnel.center().getX() + Math.round(corner.x + (i & 1) - 0.5f), tunnel.center().getY() + Math.round(corner.y + (i >> 1 & 1) - 0.5f), tunnel.center().getZ() + Math.round(corner.z + (i >> 2) - 0.5f));
			int distance = tunnel.inside().get(cell);
			if (distance >= 0) {
				sum += distance;
				count++;
			}
		}
		return count == 0 ? 0 : sum / (float) count;
	}

	/** Un punto al azar de alguna pared de ese emisor, y hacia donde mira, o null si no cierra un tunel. */
	@Nullable
	static Vec3 pointOn(BlockPos center, RandomSource random, @Nullable Vec3 near, Vector3f normal) {
		Site site = SITES.get(center);
		if (site == null || site.walls.isEmpty())
			return null;
		Wall wall = site.walls.get(random.nextInt(site.walls.size()));
		for (Wall other : near == null ? List.<Wall>of() : site.walls)
			wall = other.middle != null && (wall.middle == null || near.distanceToSqr(other.world(other.middle.middle)) < near.distanceToSqr(wall.world(wall.middle.middle))) ? other : wall;
		if (wall.patches.isEmpty() || ticks < wall.born)
			return null;
		Patch patch = wall.patches.get(random.nextInt(wall.patches.size()));
		normal.set(patch.normal).mul(SHORE + 0.02f);
		return wall.world(patch.at(random.nextFloat(), random.nextFloat(), true, 0));
	}

	static boolean isTunnel(BlockPos center) {
		Site site = SITES.get(center);
		return site != null && site.isTunnel();
	}

	/** La onda de un golpe en una pared de luz. */
	static void submitHit(LevelSubmitContext context, ClientLevel level, Vec3 point, float range, Vec3 camera, Float2FloatFunction alpha) {
		for (Site site : SITES.values()) {
			for (Wall wall : site.walls) {
				Vector3f hit = point.subtract(Vec3.atCenterOf(site.center)).toVector3f();
				Patch struck = null;
				for (Patch patch : wall.patches)
					struck = struck == null || patch.middle.distanceSquared(hit) < struck.middle.distanceSquared(hit) ? patch : struck;
				if (struck == null || struck.middle.distanceSquared(hit) > 4)
					continue;
				hit.sub(new Vector3f(struck.normal).mul(new Vector3f(hit).sub(struck.middle).dot(struck.normal)));
				PoseStack pose = context.poseStack();
				pose.pushPose();
				Vector3f eye = moveTo(pose, site.center, camera);
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 2, !isVeiled(level, camera, wall, eye), (p, buffer) -> {
					for (Patch patch : wall.patches) {
						if (patch.middle.distanceSquared(hit) < (range + 1) * (range + 1))
							glow(p, buffer, wall, patch, eye, 4, at -> alpha.get(at.distance(hit)));
					}
				});
				pose.popPose();
			}
		}
	}
}
