package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

	/** Una pared de luz. Sus coordenadas son relativas al centro del emisor. */
	private static final class Wall {
		final BlockPos center;
		final LongOpenHashSet all;
		final Direction out;
		final double born;
		final int distance;
		LongArrayList cells = new LongArrayList();
		boolean wet;
		/** Donde llega la corriente, y lo mas lejos que queda de ahi una esquina. */
		float originU, originV, most;
		BlockPos middle;

		Wall(BlockPos center, LongOpenHashSet all, Direction out, double born, int distance) {
			this.center = center;
			this.all = all;
			this.out = out;
			this.born = born;
			this.distance = distance;
			middle = center;
		}

		int cellU(long cell) {
			return out.getAxis() == Direction.Axis.X ? BlockPos.getZ(cell) - center.getZ() : BlockPos.getX(cell) - center.getX();
		}

		int cellV(long cell) {
			return out.getAxis() == Direction.Axis.Y ? BlockPos.getZ(cell) - center.getZ() : BlockPos.getY(cell) - center.getY();
		}

		private float plane() {
			int at = out.getAxis().choose(middle.getX() - center.getX(), middle.getY() - center.getY(), middle.getZ() - center.getZ());
			return wet ? at - 0.5f * out.getAxisDirection().getStep() : at;
		}

		/** Si quien mira esta del lado positivo del eje. */
		boolean isAhead(Vector3f eye) {
			return (float) out.getAxis().choose(eye.x, eye.y, eye.z) > plane();
		}

		Vector3f point(float u, float v, boolean ahead, float lift) {
			float at = plane() + (ahead ? 1 : -1) * (lift + (wet ? SHORE : 0));
			return switch (out.getAxis()) {
				case X -> new Vector3f(at, v, u);
				case Y -> new Vector3f(u, at, v);
				case Z -> new Vector3f(u, v, at);
			};
		}

		/** El sentido de giro de un cuadrado que mira hacia ese lado. */
		boolean isTurned(boolean ahead) {
			return ahead != (out.getAxis() == Direction.Axis.Z);
		}

		float fromOrigin(float u, float v) {
			return Mth.sqrt(Mth.square(u - originU) + Mth.square(v - originV));
		}

		Vec3 world(float u, float v) {
			return Vec3.atCenterOf(center).add(new Vec3(point(u, v, true, 0)));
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
				if (other.out == cap.out() && other.all.equals(cells))
					wall = other;
			}
			if (wall == null)
				wall = new Wall(site.center, cells, cap.out(), site.built ? ticks : site.start + site.tunnel.arrival(cap), cap.distance());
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

	/** Las posiciones de una pared que tienen campo, o que lo tendran al cerrarse. */
	private static void refresh(ClientLevel level, Site site, Wall wall) {
		LongArrayList cells = new LongArrayList();
		boolean wet = false;
		float sumU = 0, top = -Float.MAX_VALUE, sumV = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long cell : wall.all) {
			BlockState state = level.getBlockState(pos.set(cell));
			if (!state.is(DomeContent.FIELD) && !DomeReach.canHold(state))
				continue;
			cells.add(cell);
			wet |= !state.getFluidState().isEmpty();
			sumU += wall.cellU(cell);
			sumV += wall.cellV(cell);
			top = Math.max(top, wall.cellV(cell) + 0.5f);
		}
		wall.cells = cells;
		if (cells.isEmpty())
			return;
		wall.wet = wet;
		float u = sumU / cells.size(), v = sumV / cells.size(), least = Float.MAX_VALUE;
		wall.originU = u;
		wall.originV = wall.out.getAxis() == Direction.Axis.Y ? v : top - HANG;
		wall.most = 0;
		for (long cell : cells) {
			int cu = wall.cellU(cell), cv = wall.cellV(cell);
			float distance = Mth.square(cu - u) + Mth.square(cv - v);
			if (distance < least) {
				least = distance;
				wall.middle = BlockPos.of(cell);
			}
			for (int i = 0; i < 4; i++)
				wall.most = Math.max(wall.most, wall.fromOrigin(cu + i % 2 - 0.5f, cv + i / 2 - 0.5f));
		}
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
		points.add(wall.cells.isEmpty() ? underRoof(tunnel, end) : wall.point(wall.originU, wall.originV, wall.out.getAxisDirection() == Direction.AxisDirection.NEGATIVE, SHORE));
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
				double plane = wall.world(0, 0).get(wall.out.getAxis()), a = eye.get(wall.out.getAxis()) - plane, b = target.get(wall.out.getAxis()) - plane;
				if (a * b >= 0)
					continue;
				Vec3 point = eye.lerp(target, a / (a - b));
				BlockPos at = BlockPos.containing(point);
				long cell = switch (wall.out.getAxis()) {
					case X -> BlockPos.asLong(wall.middle.getX(), at.getY(), at.getZ());
					case Y -> BlockPos.asLong(at.getX(), wall.middle.getY(), at.getZ());
					case Z -> BlockPos.asLong(at.getX(), at.getY(), wall.middle.getZ());
				};
				if (wall.all.contains(cell) && ticks >= wall.born)
					return true;
			}
		}
		return false;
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

	private static boolean isVeiled(ClientLevel level, Vec3 camera, Wall wall, boolean ahead) {
		Vec3 target = Vec3.atCenterOf(wall.center).add(new Vec3(wall.point(wall.cellU(wall.middle.asLong()), wall.cellV(wall.middle.asLong()), ahead, 0.2f)));
		return isVeiled(level, camera, target);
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
		float at(float u, float v);
	}

	private static void wall(LevelSubmitContext context, ClientLevel level, PoseStack pose, Site site, Wall wall, Vector3f eye, Vec3 camera, double now, float opacity) {
		float front = (float) (now - wall.born) * OPEN_SPEED;
		if (front <= 0 || wall.cells.isEmpty())
			return;
		boolean ahead = wall.isAhead(eye), clear = !isVeiled(level, camera, wall, ahead), open = front >= wall.most + 1;
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		LightSheets.submitSurface(context, pose, clear, (p, buffer) -> {
			for (long cell : wall.cells)
				surface(p, buffer, sprite, wall, cell, ahead, open ? 1 : 4, open ? (u, v) -> opacity : (u, v) -> Math.clamp((front - wall.fromOrigin(u, v)) / 0.8f, 0, 1));
		});
		float settled = (front - wall.most - 1) / OPEN_SPEED, flash = open ? (float) Math.max(0, 1 - settled / LightSheets.FLASH_TICKS) * FLASH_ALPHA : 0;
		float height = site.beam == null ? 0 : site.beam.length;
		float wave = (wave(now, site.start) - height - wall.distance) / DomeTunnel.STREAM_SPEED * WAVE_SPEED;
		boolean waving = open && wave > -WAVE_LENGTH && wave < wall.most + WAVE_LENGTH;
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear, (p, buffer) -> {
			if (!open || waving || flash > 0) {
				for (long cell : wall.cells)
					glow(p, buffer, wall, cell, ahead, 4, (u, v) -> {
						float distance = wall.fromOrigin(u, v);
						if (!open)
							return LightSheets.GLOW_ALPHA * Math.clamp((front - distance) / 0.4f, 0, 1) * Math.clamp(1 - (front - distance) / LightSheets.GLOW_LENGTH, 0, 1);
						return Math.max(flash, opacity * WAVE_ALPHA * Math.max(0, 1 - Math.abs(distance - wave) / WAVE_LENGTH));
					});
			}
			for (long cell : wall.cells)
				rim(p, buffer, wall, cell, ahead, front, opacity, now);
		});
	}

	/** El borde blanco que ondula donde la luz toca las paredes del tunel. */
	private static void rim(PoseStack.Pose pose, VertexConsumer buffer, Wall wall, long cell, boolean ahead, float front, float opacity, double now) {
		int cu = wall.cellU(cell), cv = wall.cellV(cell);
		for (int side = 0; side < 4; side++) {
			boolean acrossU = side < 2;
			int way = side % 2 == 0 ? -1 : 1;
			Direction.Axis axis = wall.out.getAxis() == Direction.Axis.X ? acrossU ? Direction.Axis.Z : Direction.Axis.Y : wall.out.getAxis() == Direction.Axis.Y ? acrossU ? Direction.Axis.X : Direction.Axis.Z : acrossU ? Direction.Axis.X : Direction.Axis.Y;
			if (wall.all.contains(BlockPos.offset(cell, Direction.fromAxisAndDirection(axis, way < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE))))
				continue;
			int base = acrossU ? cv : cu;
			float edge = (acrossU ? cu : cv) + 0.5f * way;
			for (int i = 0; i < 4; i++) {
				float t0 = base - 0.5f + i / 4f, t1 = t0 + 0.25f, w0 = ripple(t0 + side * 3, now), w1 = ripple(t1 + side * 3, now);
				float u0 = acrossU ? edge : t0, v0 = acrossU ? t0 : edge, u1 = acrossU ? edge : t1, v1 = acrossU ? t1 : edge;
				float alpha = 0.5f * opacity * Math.clamp((front - wall.fromOrigin(u0, v0)) / 0.8f, 0, 1);
				if (alpha <= 0)
					continue;
				Vector3f a = wall.point(u0, v0, ahead, 0.006f), b = wall.point(u1, v1, ahead, 0.006f);
				Vector3f c = wall.point(acrossU ? edge - way * w1 : t1, acrossU ? t1 : edge - way * w1, ahead, 0.006f), d = wall.point(acrossU ? edge - way * w0 : t0, acrossU ? t0 : edge - way * w0, ahead, 0.006f);
				// El giro depende del lado del cuadrado en que esta la tira.
				if (wall.isTurned(ahead) != (acrossU == way > 0)) {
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

	private static void surface(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, Wall wall, long cell, boolean ahead, int pieces, Light light) {
		squares(wall, cell, ahead, pieces, light, (u, v, alpha, s, t) -> {
			Vector3f at = wall.point(u, v, ahead, 0);
			float fog = DomeRenderer.clearOfFog(pose, new DomeMesh.Vertex(at.x, at.y, at.z, 0, 0));
			buffer.addVertex(pose, at.x, at.y, at.z).setColor(DomeRenderer.SHADE, DomeRenderer.SHADE, DomeRenderer.SHADE, Math.round(255 * alpha * LightLook.alpha() * fog)).setUv(sprite.getU(s), sprite.getV(t)).setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
		});
	}

	private static void glow(PoseStack.Pose pose, VertexConsumer buffer, Wall wall, long cell, boolean ahead, int pieces, Light light) {
		squares(wall, cell, ahead, pieces, light, (u, v, alpha, s, t) -> {
			Vector3f at = wall.point(u, v, ahead, 0.004f);
			LightSheets.glowing(buffer.addVertex(pose, at.x, at.y, at.z), pose, alpha * DomeRenderer.clearOfFog(pose, new DomeMesh.Vertex(at.x, at.y, at.z, 0, 0)));
		});
	}

	@FunctionalInterface
	private interface Corner {
		void draw(float u, float v, float alpha, float s, float t);
	}

	/** Divide una posicion de la pared en cuadrados, mirando a quien la ve. */
	private static void squares(Wall wall, long cell, boolean ahead, int pieces, Light light, Corner corner) {
		float u0 = wall.cellU(cell) - 0.5f, v0 = wall.cellV(cell) - 0.5f;
		boolean turned = wall.isTurned(ahead);
		float[] alpha = new float[4];
		for (int i = 0; i < pieces * pieces; i++) {
			float s = i % pieces / (float) pieces, t = i / pieces / (float) pieces, size = 1f / pieces, sum = 0;
			for (int c = 0; c < 4; c++)
				sum += alpha[c] = light.at(u0 + s + (c == 1 || c == 2 ? size : 0), v0 + t + (c >= 2 ? size : 0));
			for (int n = 0; n < 4 && sum > 0; n++) {
				int c = turned ? 3 - n : n;
				float cs = s + (c == 1 || c == 2 ? size : 0), ct = t + (c >= 2 ? size : 0);
				corner.draw(u0 + cs, v0 + ct, alpha[c], cs, ct);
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
			if (front <= 0 || wall.cells.isEmpty())
				continue;
			boolean ahead = wall.isAhead(eye), clear = !isVeiled(level, camera, wall, ahead);
			int step = wall.world(wall.originU, wall.originV).distanceToSqr(camera) < 81 ? 1 : 2;
			LightSheets.submitSurface(context, pose, clear, (p, buffer) -> scan(wall, front, step, gone, 2, ahead, (u, v, s, t) -> {
				Vector3f at = wall.point(u, v, ahead, 0);
				buffer.addVertex(p, at.x, at.y, at.z).setColor(DomeRenderer.SHADE, DomeRenderer.SHADE, DomeRenderer.SHADE, Math.round(255 * opacity * LightLook.alpha())).setUv(sprite.getU(s), sprite.getV(t)).setOverlay(OverlayTexture.NO_OVERLAY)
						.setLight(FULL_BRIGHT).setNormal(p, 0, 1, 0);
			}));
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear, (p, buffer) -> scan(wall, front, step, gone, gone + LightSheets.DISSOLVE_EDGE, ahead, (u, v, s, t) -> {
				Vector3f at = wall.point(u, v, ahead, 0.004f);
				LightSheets.glowing(buffer.addVertex(p, at.x, at.y, at.z), p, LightSheets.GLOW_ALPHA);
			}));
		}
		pose.popPose();
	}

	@FunctionalInterface
	private interface Pixel {
		void draw(float u, float v, float s, float t);
	}

	/** Los pixeles de una pared que desaparecen entre min y max, uniendo los seguidos de cada fila. */
	private static void scan(Wall wall, float front, int step, float min, float max, boolean ahead, Pixel action) {
		boolean turned = wall.isTurned(ahead);
		for (long cell : wall.cells) {
			int cu = wall.cellU(cell), cv = wall.cellV(cell);
			for (int row = 0; row < 16; row += step) {
				int begin = -1;
				for (int column = 0; column <= 16; column += step) {
					boolean draw = false;
					if (column < 16) {
						float order = DissolvePattern.at(cu * 16 + column + step / 2, cv * 16 + row + step / 2);
						draw = order >= min && order < max && wall.fromOrigin(cu - 0.5f + column / 16f, cv - 0.5f + row / 16f) < front;
					}
					if (draw && begin < 0) {
						begin = column;
					} else if (!draw && begin >= 0) {
						float[] s = {begin / 16f, column / 16f}, t = {row / 16f, (row + step) / 16f};
						for (int n = 0; n < 4; n++) {
							int c = turned ? 3 - n : n;
							float cs = s[c == 1 || c == 2 ? 1 : 0], ct = t[c >= 2 ? 1 : 0];
							action.draw(cu - 0.5f + cs, cv - 0.5f + ct, cs, ct);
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
			if (since <= 0 || alpha <= 0)
				continue;
			boolean ahead = wall.isAhead(eye);
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 2, !isVeiled(level, camera, wall, ahead), (p, buffer) -> {
				for (long cell : wall.cells)
					glow(p, buffer, wall, cell, ahead, 1, (u, v) -> alpha);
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
			wall = near.distanceToSqr(Vec3.atCenterOf(other.middle)) < near.distanceToSqr(Vec3.atCenterOf(wall.middle)) ? other : wall;
		if (wall.cells.isEmpty() || ticks < wall.born)
			return null;
		long cell = wall.cells.getLong(random.nextInt(wall.cells.size()));
		normal.set(wall.out.step()).mul(SHORE + 0.02f);
		return wall.world(wall.cellU(cell) + random.nextFloat() - 0.5f, wall.cellV(cell) + random.nextFloat() - 0.5f);
	}

	static boolean isTunnel(BlockPos center) {
		Site site = SITES.get(center);
		return site != null && site.isTunnel();
	}

	/** La onda de un golpe en una pared de luz. */
	static void submitHit(LevelSubmitContext context, ClientLevel level, Vec3 point, float range, Vec3 camera, Float2FloatFunction alpha) {
		for (Site site : SITES.values()) {
			for (Wall wall : site.walls) {
				Vec3 hit = point.subtract(Vec3.atCenterOf(site.center));
				Direction.Axis axis = wall.out.getAxis();
				if (Math.abs(hit.get(axis) - wall.plane()) > 1.2 || point.distanceToSqr(Vec3.atCenterOf(wall.middle)) > 400)
					continue;
				float u = (float) (axis == Direction.Axis.X ? hit.z : hit.x), v = (float) (axis == Direction.Axis.Y ? hit.z : hit.y);
				PoseStack pose = context.poseStack();
				pose.pushPose();
				Vector3f eye = moveTo(pose, site.center, camera);
				boolean ahead = wall.isAhead(eye);
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 2, !isVeiled(level, camera, wall, ahead), (p, buffer) -> {
					for (long cell : wall.cells) {
						if (Mth.square(wall.cellU(cell) - u) + Mth.square(wall.cellV(cell) - v) < (range + 1) * (range + 1))
							glow(p, buffer, wall, cell, ahead, 4, (a, b) -> alpha.get(Mth.sqrt(Mth.square(a - u) + Mth.square(b - v))));
					}
				});
				pose.popPose();
			}
		}
	}
}
