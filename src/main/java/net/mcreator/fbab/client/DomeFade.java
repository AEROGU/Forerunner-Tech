package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.dome.DomeReach;

/**
 * La parte de una cupula que se queda sin fuerza lejos de una abertura. Se va haciendo
 * transparente y acaba en un borde que ondula, como si el campo quisiera avanzar y no pudiera.
 * Acaba igual por los lados en los que se corta de golpe (DomeBorder).
 *
 * Cambia en cada fotograma, asi que no va en la malla de los chunks, pero son pocos trozos.
 */
@Environment(EnvType.CLIENT)
final class DomeFade {
	static final DomeFade NONE = new DomeFade(LongSet.of(), List.of(), null, null, null);
	/** Ultimos bloques en los que se debilita. */
	private static final float LENGTH = 5;
	private static final float MIN_ALPHA = 0.15f, EDGE = 0.6f, EDGE_ALPHA = 0.6f;
	/** Donde acaba el campo, en fuerza restante, y cuanto se mueve el borde. */
	private static final float LIMIT = 0.45f, SWAY = 0.35f, SURGE = 0.45f;
	/** Con menos de esto no se ve ni cuando el borde avanza mas. */
	static final float LEAST = LIMIT - SWAY - SURGE;
	/** En cuantas partes se divide cada lado de un cuarto por donde pasa el borde, y hasta que distancia hace falta. */
	private static final int EDGE_PARTS = 3;
	private static final float DETAIL_RANGE = 20;

	/** Posiciones cuyos trozos se dibujan aqui y no en los bloques. */
	final LongSet cells;
	private final List<Piece> pieces;
	private final DomeMesh mesh;
	private final Long2FloatMap energy;
	private final DomeBorder border;
	/** A esta distancia de la ultima posicion con campo se acaba el que llega a un hueco del terreno, y lo rapido que lo hace. */
	private static final float GAP = 1.45f, GAP_SLOPE = 8;
	/** Distancia a la posicion con campo mas cercana, de las que ha mirado energyAt la ultima vez. */
	private float nearest;
	/** Lo ya calculado en la ultima posicion: sus trozos comparten casi todas las esquinas. */
	private final Map<DomeMesh.Vertex, Sample> samples = new HashMap<>();
	private long sampled = Long.MIN_VALUE;
	/** Fuerza y distancia al borde de las posiciones que la rodean, para no buscarlas una y otra vez. */
	private Around energies, distances;

	/** Un punto de la superficie con lo que le queda ahi al campo y lo opaco que se ve. */
	private record Point(DomeMesh.Vertex vertex, float energy, float alpha) {
		private static Point between(Point a, Point b, float t) {
			return new Point(DomeMesh.Vertex.between(a.vertex, b.vertex, t), a.energy + (b.energy - a.energy) * t, a.alpha + (b.alpha - a.alpha) * t);
		}
	}

	/**
	 * @param side   si toca agua
	 * @param detail si es de los que solo se dibujan de cerca o solo de lejos; si no, null
	 */
	private record Piece(Point[] shape, Vector3f middle, float weakest, DomeWater.Side side, @Nullable Detail detail) {
	}

	/** Un cuarto por el que pasa el borde esta dos veces: entero para verlo de lejos, y en trozos pequenos para verlo de cerca. */
	private record Detail(Vector3f middle, boolean near) {
		private boolean isDrawn(Vector3f eye) {
			return middle.distanceSquared(eye) < DETAIL_RANGE * DETAIL_RANGE == near;
		}
	}

	private DomeFade(LongSet cells, List<Piece> pieces, DomeMesh mesh, Long2FloatMap energy, DomeBorder border) {
		this.cells = cells;
		this.pieces = pieces;
		this.mesh = mesh;
		this.energy = energy;
		this.border = border;
	}

	static DomeFade of(ClientLevel level, DomeMesh mesh, DomeReach reach) {
		Long2FloatMap energy = reach.energy();
		LongSet weak = new LongOpenHashSet(), cells = new LongOpenHashSet();
		for (Long2FloatMap.Entry entry : energy.long2FloatEntrySet()) {
			if (entry.getFloatValue() < LENGTH)
				weak.add(entry.getLongKey());
		}
		DomeBorder border = new DomeBorder(reach);
		border.addCells(weak);
		for (long cell : weak) {
			for (int side = 0; side < 27; side++) {
				long near = BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
				if (mesh.byCell.containsKey(near))
					cells.add(near);
			}
		}
		if (cells.isEmpty())
			return NONE;
		// Y los bloques solidos de al lado: su trozo puede asomar por un hueco sin campo.
		for (long cell : cells.toLongArray()) {
			for (int side = 0; side < 27; side++) {
				long near = BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
				if (reach.isSolid(near) && mesh.byCell.containsKey(near))
					cells.add(near);
			}
		}
		DomeFade fade = new DomeFade(cells, new ArrayList<>(), mesh, energy, border);
		DomeCrossings.Water water = new DomeCrossings.Water(level, mesh.dome);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long cell : cells) {
			float surface = DomeWater.heldTop(level, pos.set(cell), mesh.dome);
			if (Float.isNaN(surface))
				surface = DomeCrossings.surfaceAt(level, pos.set(cell));
			if (Float.isNaN(surface))
				surface = DomeCrossings.surfaceBeside(level, pos.set(cell));
			surface -= mesh.dome.center().getY() + 0.5f;
			boolean whole = DomeRenderer.isWhole(reach, cell);
			for (DomeMesh.Patch patch : mesh.byCell.get(cell)) {
				if (patch.shape().size() == 4 && patch.shape().get(0) == patch.corners()[0]) {
					// En cuartos, y mas pequenos donde puede pasar el borde, para que ondule con suavidad.
					for (int i = 0; i < 4; i++) {
						float u = i % 2 / 2f, v = i / 2 / 2f;
						List<DomeMesh.Vertex> quarter = square(patch, u, v, 0.5f);
						boolean atEdge = fade.isAtEdge(cell, quarter);
						DomeMesh.Vertex middle = DomeRenderer.point(patch, u + 0.25f, v + 0.25f);
						Vector3f at = new Vector3f(middle.x(), middle.y(), middle.z());
						for (List<DomeMesh.Vertex> shape : DomeRenderer.shown(mesh, reach, quarter, whole, true))
							fade.add(water, cell, surface, shape, atEdge ? new Detail(at, false) : null);
						for (int j = 0; atEdge && j < EDGE_PARTS * EDGE_PARTS; j++) {
							List<DomeMesh.Vertex> square = square(patch, u + j % EDGE_PARTS * 0.5f / EDGE_PARTS, v + j / EDGE_PARTS * 0.5f / EDGE_PARTS, 0.5f / EDGE_PARTS);
							for (List<DomeMesh.Vertex> shape : DomeRenderer.shown(mesh, reach, square, whole, true))
								fade.add(water, cell, surface, shape, new Detail(at, true));
						}
					}
				} else {
					for (List<DomeMesh.Vertex> shape : DomeRenderer.shown(mesh, reach, patch.shape(), whole, true))
						fade.add(water, cell, surface, shape, null);
				}
			}
		}
		return fade;
	}

	private static List<DomeMesh.Vertex> square(DomeMesh.Patch patch, float u, float v, float size) {
		return List.of(DomeRenderer.point(patch, u, v), DomeRenderer.point(patch, u, v + size), DomeRenderer.point(patch, u + size, v + size), DomeRenderer.point(patch, u + size, v));
	}

	/** Si el borde o su brillo pueden pasar por ahi al ondular. */
	private boolean isAtEdge(long cell, List<DomeMesh.Vertex> shape) {
		float weakest = LENGTH, strongest = DomeReach.FLOOR;
		for (DomeMesh.Vertex vertex : shape) {
			float left = leftAt(cell, vertex);
			weakest = Math.min(weakest, left);
			strongest = Math.max(strongest, left);
		}
		return weakest < LIMIT + SWAY + EDGE && strongest > LEAST;
	}

	/** Lo que asoma del agua y lo que queda debajo van por separado: solo una de las dos partes se ve a traves de ella. */
	private void add(DomeCrossings.Water water, long cell, float surface, List<DomeMesh.Vertex> shape, @Nullable Detail detail) {
		if (Float.isNaN(surface) || !DomeCrossings.crosses(shape, surface)) {
			add(water, cell, shape, detail);
			return;
		}
		add(water, cell, DomeMesh.clip(shape, new DomeMesh.Cut(0, -1, 0, -surface)), detail);
		add(water, cell, DomeMesh.clip(shape, new DomeMesh.Cut(0, 1, 0, surface)), detail);
	}

	private void add(DomeCrossings.Water water, long cell, List<DomeMesh.Vertex> shape, @Nullable Detail detail) {
		if (shape.size() < 3)
			return;
		Point[] points = new Point[shape.size()];
		Vector3f middle = new Vector3f();
		float weakest = LENGTH, strongest = DomeReach.FLOOR;
		for (int i = 0; i < points.length; i++) {
			DomeMesh.Vertex vertex = shape.get(i);
			points[i] = pointAt(cell, vertex);
			weakest = Math.min(weakest, points[i].energy);
			strongest = Math.max(strongest, points[i].energy);
			middle.add(vertex.x(), vertex.y(), vertex.z());
		}
		if (strongest > LEAST)
			pieces.add(new Piece(points, middle.div(points.length), weakest, water.sideOf(cell, middle), detail));
	}

	/** Los valores de un mapa hasta tres posiciones alrededor de una; las coordenadas son relativas al centro del domo. */
	static final class Around {
		private static final int RANGE = 3, SIZE = 2 * RANGE + 1;
		private final BlockPos center;
		private final Long2FloatMap map;
		private final int x, y, z;
		private final float[] values = new float[SIZE * SIZE * SIZE];
		private final boolean[] known = new boolean[values.length];

		Around(BlockPos center, long cell, Long2FloatMap map) {
			this.center = center;
			this.map = map;
			x = BlockPos.getX(cell) - center.getX();
			y = BlockPos.getY(cell) - center.getY();
			z = BlockPos.getZ(cell) - center.getZ();
		}

		float at(int cx, int cy, int cz) {
			int dx = cx - x + RANGE, dy = cy - y + RANGE, dz = cz - z + RANGE;
			boolean near = dx >= 0 && dx < SIZE && dy >= 0 && dy < SIZE && dz >= 0 && dz < SIZE;
			int index = (dy * SIZE + dz) * SIZE + dx;
			if (near && known[index])
				return values[index];
			float value = map.get(BlockPos.asLong(center.getX() + cx, center.getY() + cy, center.getZ() + cz));
			if (near) {
				values[index] = value;
				known[index] = true;
			}
			return value;
		}
	}

	/** @param power lo fuerte que es ahi el campo, de 0 a 1, sin contar lo cerca que tenga un borde */
	private record Sample(Point point, float power) {
	}

	private Sample sampleAt(long cell, DomeMesh.Vertex vertex) {
		if (cell != sampled) {
			samples.clear();
			sampled = cell;
			energies = new Around(mesh.dome.center(), cell, energy);
			distances = new Around(mesh.dome.center(), cell, border.distances);
		}
		return samples.computeIfAbsent(vertex, key -> {
			float side = border.at(mesh.dome.center(), distances, key), strength = energyAt(energies, key, 1);
			if (Float.isNaN(side)) {
				// Un hueco entre bloques solidos, sin campo al lado: ahi no hay barrera, aunque la cupula pase por el.
				side = Math.clamp((GAP - nearest) * GAP_SLOPE, -DomeBorder.MAX, DomeBorder.MAX);
			}
			// Mas alla de donde llega la onda da igual la fuerza que haya.
			if (Float.isNaN(strength))
				strength = side < -SWAY - SURGE ? LENGTH : energyAt(energies, key, 2);
			if (Float.isNaN(strength))
				strength = DomeReach.FLOOR;
			float alpha = Math.min(strength / (LENGTH - 1), side / DomeBorder.REACH);
			return new Sample(new Point(key, Math.min(strength, LIMIT + side), Math.clamp(MIN_ALPHA + (1 - MIN_ALPHA) * alpha, 0, 1)), Math.clamp(strength / (LENGTH - 1), 0, 1));
		});
	}

	private Point pointAt(long cell, DomeMesh.Vertex vertex) {
		return sampleAt(cell, vertex).point;
	}

	/** Si se dibuja aqui y la onda puede llegar a esa posicion, aunque en ella no haya campo. */
	boolean reaches(long cell) {
		return cells.contains(cell) && (energy.get(cell) >= DomeReach.FLOOR || border.isNear(cell));
	}

	/** Lo que le queda al campo en un punto de esa posicion. */
	float leftAt(long cell, DomeMesh.Vertex vertex) {
		return pointAt(cell, vertex).energy;
	}

	/** Parte del brillo de un punto que se ve ahora mismo: nada donde el campo ya se ha acabado. */
	static float shareAt(DomeMesh.Vertex p, float left, double now) {
		return Math.clamp((left - limitAt(p, now)) / EDGE, 0, 1);
	}

	/** Lo fuerte que es el campo en un punto, de 0 a 1, sin contar lo cerca que tenga un borde. */
	float powerAt(long cell, DomeMesh.Vertex vertex) {
		return sampleAt(cell, vertex).power;
	}

	/** Fuerza en un punto: la media de las posiciones que la tienen hasta esa distancia, o NaN si no hay ninguna. */
	private float energyAt(Around energies, DomeMesh.Vertex vertex, int range) {
		int x = Math.round(vertex.x()), y = Math.round(vertex.y()), z = Math.round(vertex.z());
		float sum = 0, total = 0;
		nearest = Float.MAX_VALUE;
		int size = 2 * range + 1;
		for (int side = 0; side < size * size * size; side++) {
			int cx = x + side % size - range, cy = y + side / size % size - range, cz = z + side / (size * size) - range;
			float strength = energies.at(cx, cy, cz);
			// El campo entero que haya al otro lado de un techo no cuenta.
			if (strength < DomeReach.FLOOR || strength == DomeReach.FULL && Math.abs(cy - energies.y) > 1)
				continue;
			float distance = (float) Math.sqrt((cx - vertex.x()) * (cx - vertex.x()) + (cy - vertex.y()) * (cy - vertex.y()) + (cz - vertex.z()) * (cz - vertex.z())), weight = range + 0.6f - distance;
			nearest = Math.min(nearest, distance);
			if (weight > 0) {
				sum += Math.min(strength, LENGTH) * weight;
				total += weight;
			}
		}
		return total == 0 ? Float.NaN : sum / total;
	}

	/** Donde acaba el campo ahora mismo: avanza despacio a empujones y retrocede, con ondas a lo largo del borde. */
	private static float limitAt(DomeMesh.Vertex p, double now) {
		double waves = Math.sin(1.9 * p.x() + 1.1 * p.y() + 1.6 * p.z() + now * 0.23) + Math.sin(2.3 * p.z() - 1.4 * p.x() + 0.8 * p.y() - now * 0.17);
		double push = 0.5 + 0.5 * Math.sin(now * 0.11 + 0.35 * (p.x() - p.z()));
		return (float) (LIMIT - SURGE * push * push + SWAY * 0.5 * waves);
	}

	/**
	 * @param height hasta donde ha bajado el campo que se esta formando
	 * @param veiled si hay algo translucido delante de todo el domo
	 */
	void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, int radius, boolean veiled, float height, double now, float opacity) {
		if (pieces.isEmpty())
			return;
		// Lo que se ve a traves de la cupula que tiene delante, y lo que se ve sin nada en medio.
		List<Point[]> behind = new ArrayList<>(), behindEdges = new ArrayList<>(), clear = new ArrayList<>(), clearEdges = new ArrayList<>();
		boolean outside = eye.length() > radius, wet = DomeRenderer.isEyeWet();
		for (Piece piece : pieces) {
			Vector3f middle = piece.middle;
			if (middle.y < height - 1 || piece.detail != null && !piece.detail.isDrawn(eye))
				continue;
			Point[] shape = clip(piece.shape, point -> point.vertex.y() - height);
			boolean edge = piece.weakest < LIMIT + SWAY + EDGE;
			if (edge) {
				shape = clip(left(shape, now), Point::energy);
				edge = false;
				for (Point point : shape)
					edge |= point.energy < EDGE;
			}
			if (shape.length < 3)
				continue;
			boolean inner = (eye.x - middle.x) * middle.x + (eye.y - middle.y) * middle.y + (eye.z - middle.z) * middle.z < 0;
			if (inner) {
				// Visto desde dentro del domo, el sentido de giro es el contrario.
				Point[] reversed = new Point[shape.length];
				for (int i = 0; i < shape.length; i++)
					reversed[i] = shape[shape.length - 1 - i];
				shape = reversed;
			}
			boolean covered = veiled || inner && outside || piece.side.isBehindWater(outside, wet);
			(covered ? behind : clear).add(shape);
			if (edge)
				(covered ? behindEdges : clearEdges).add(shape);
		}
		submit(context, pose, eye, behind, behindEdges, false, opacity);
		submit(context, pose, eye, clear, clearEdges, true, opacity);
	}

	private static void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, List<Point[]> shapes, List<Point[]> edges, boolean afterWater, float opacity) {
		if (shapes.isEmpty())
			return;
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		LightSheets.submitSurface(context, pose, afterWater, (p, buffer) -> {
			for (Point[] shape : shapes)
				quads(shape, point -> surface(p, buffer, sprite, point, opacity));
		});
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, afterWater, (p, buffer) -> {
			for (Point[] shape : edges)
				quads(shape, point -> glow(p, buffer, eye, point));
		});
	}

	/** Los mismos puntos con lo que le queda al campo desde cada uno hasta donde acaba ahora mismo. */
	private static Point[] left(Point[] shape, double now) {
		Point[] result = new Point[shape.length];
		for (int i = 0; i < shape.length; i++)
			result[i] = new Point(shape[i].vertex, shape[i].energy - limitAt(shape[i].vertex, now), shape[i].alpha);
		return result;
	}

	/** Lo que queda de un poligono donde el valor es positivo. */
	private static Point[] clip(Point[] shape, ToDoubleFunction<Point> value) {
		float[] values = new float[shape.length];
		boolean whole = true;
		for (int i = 0; i < shape.length; i++) {
			values[i] = (float) value.applyAsDouble(shape[i]);
			whole &= values[i] >= 0;
		}
		if (whole)
			return shape;
		Point[] result = new Point[shape.length * 2];
		int size = 0;
		for (int i = 0; i < shape.length; i++) {
			int j = (i + 1) % shape.length;
			if (values[i] >= 0)
				result[size++] = shape[i];
			if (values[i] >= 0 != values[j] >= 0)
				result[size++] = Point.between(shape[i], shape[j], values[i] / (values[i] - values[j]));
		}
		return Arrays.copyOf(result, size);
	}

	private interface Corner {
		void draw(Point point);
	}

	private static void quads(Point[] shape, Corner action) {
		for (int i = 1; i + 1 < shape.length; i += 2) {
			action.draw(shape[0]);
			action.draw(shape[i]);
			action.draw(shape[i + 1]);
			action.draw(shape[Math.min(i + 2, shape.length - 1)]);
		}
	}

	private static void surface(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, Point point, float opacity) {
		DomeMesh.Vertex p = point.vertex;
		int alpha = Math.round(255 * LightLook.alpha() * opacity * point.alpha * DomeRenderer.clearOfFog(pose, p));
		buffer.addVertex(pose, p.x(), p.y(), p.z()).setColor(DomeRenderer.SHADE, DomeRenderer.SHADE, DomeRenderer.SHADE, alpha).setUv(sprite.getU(p.u()), sprite.getV(p.v())).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightSheets.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	/** El borde brilla, y el brillo va un poco por delante de la superficie, hacia quien mira. */
	private static void glow(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, Point point) {
		DomeMesh.Vertex p = point.vertex;
		float scale = (eye.x - p.x()) * p.x() + (eye.y - p.y()) * p.y() + (eye.z - p.z()) * p.z() < 0 ? 0.999f : 1.001f;
		float near = Math.clamp(1 - point.energy / EDGE, 0, 1);
		LightSheets.glowing(buffer.addVertex(pose, p.x() * scale, p.y() * scale, p.z() * scale), pose, EDGE_ALPHA * near * near * DomeRenderer.clearOfFog(pose, p));
	}
}
