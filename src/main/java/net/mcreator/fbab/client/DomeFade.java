package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.dome.DomeReach;

/**
 * La parte de una cupula que se queda sin fuerza lejos de una abertura. Se va haciendo
 * transparente y acaba en un borde que ondula, como si el campo quisiera avanzar y no pudiera.
 *
 * Cambia en cada fotograma, asi que no va en la malla de los chunks, pero son pocos trozos.
 */
@Environment(EnvType.CLIENT)
final class DomeFade {
	static final DomeFade NONE = new DomeFade(LongSet.of(), List.of());
	/** Ultimos bloques en los que se debilita. */
	private static final float LENGTH = 5;
	private static final float MIN_ALPHA = 0.15f, EDGE = 0.6f, EDGE_ALPHA = 0.6f;
	/** Donde acaba el campo, en fuerza restante, y cuanto se mueve el borde. */
	private static final float LIMIT = 0.45f, SWAY = 0.35f, SURGE = 0.45f;

	/** Posiciones cuyos trozos se dibujan aqui y no en los bloques. */
	final LongSet cells;
	private final List<Piece> pieces;

	/** Un punto de la superficie con la fuerza que tiene ahi el campo. */
	private record Point(DomeMesh.Vertex vertex, float energy) {
		private static Point between(Point a, Point b, float t) {
			return new Point(DomeMesh.Vertex.between(a.vertex, b.vertex, t), a.energy + (b.energy - a.energy) * t);
		}
	}

	private record Piece(Point[] shape, Vector3f middle, float weakest) {
	}

	private DomeFade(LongSet cells, List<Piece> pieces) {
		this.cells = cells;
		this.pieces = pieces;
	}

	static DomeFade of(DomeMesh mesh, DomeReach reach) {
		Long2FloatMap energy = reach.energy();
		LongSet cells = new LongOpenHashSet();
		for (Long2FloatMap.Entry entry : energy.long2FloatEntrySet()) {
			if (entry.getFloatValue() >= LENGTH)
				continue;
			long cell = entry.getLongKey();
			for (int side = 0; side < 27; side++) {
				long near = BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
				if (mesh.byCell.containsKey(near))
					cells.add(near);
			}
		}
		if (cells.isEmpty())
			return NONE;
		List<Piece> pieces = new ArrayList<>();
		for (long cell : cells) {
			boolean whole = DomeRenderer.isWhole(reach, cell);
			for (DomeMesh.Patch patch : mesh.byCell.get(cell)) {
				if (patch.shape().size() == 4 && patch.shape().get(0) == patch.corners()[0]) {
					// En cuartos, para que el borde ondule con suavidad.
					for (int i = 0; i < 4; i++) {
						float u = i % 2 / 2f, v = i / 2 / 2f;
						List<DomeMesh.Vertex> quarter = List.of(DomeRenderer.point(patch, u, v), DomeRenderer.point(patch, u, v + 0.5f), DomeRenderer.point(patch, u + 0.5f, v + 0.5f), DomeRenderer.point(patch, u + 0.5f, v));
						for (List<DomeMesh.Vertex> shape : DomeRenderer.shown(mesh, reach, quarter, whole))
							add(pieces, mesh, energy, cell, shape);
					}
				} else {
					for (List<DomeMesh.Vertex> shape : DomeRenderer.shown(mesh, reach, patch.shape(), whole))
						add(pieces, mesh, energy, cell, shape);
				}
			}
		}
		return new DomeFade(cells, pieces);
	}

	private static void add(List<Piece> pieces, DomeMesh mesh, Long2FloatMap energy, long cell, List<DomeMesh.Vertex> shape) {
		Point[] points = new Point[shape.size()];
		Vector3f middle = new Vector3f();
		float weakest = LENGTH, strongest = DomeReach.FLOOR;
		for (int i = 0; i < points.length; i++) {
			DomeMesh.Vertex vertex = shape.get(i);
			points[i] = new Point(vertex, energyAt(mesh, energy, cell, vertex));
			weakest = Math.min(weakest, points[i].energy);
			strongest = Math.max(strongest, points[i].energy);
			middle.add(vertex.x(), vertex.y(), vertex.z());
		}
		if (strongest > LIMIT - SWAY - SURGE)
			pieces.add(new Piece(points, middle.div(points.length), weakest));
	}

	/** Fuerza en un punto: la media de las posiciones cercanas que la tienen, si la que lo dibuja llega a tenerla. */
	private static float energyAt(DomeMesh mesh, Long2FloatMap energy, long cell, DomeMesh.Vertex vertex) {
		BlockPos center = mesh.dome.center();
		int ownY = BlockPos.getY(cell) - center.getY();
		int x = Math.round(vertex.x()), y = Math.round(vertex.y()), z = Math.round(vertex.z());
		float sum = 0, total = 0;
		for (int side = 0; side < 27; side++) {
			int cx = x + side % 3 - 1, cy = y + side / 3 % 3 - 1, cz = z + side / 9 - 1;
			float strength = energy.get(BlockPos.asLong(center.getX() + cx, center.getY() + cy, center.getZ() + cz));
			// El campo entero que haya al otro lado de un techo no cuenta.
			if (strength < DomeReach.FLOOR || strength == DomeReach.FULL && Math.abs(cy - ownY) > 1)
				continue;
			float weight = 1.6f - (float) Math.sqrt((cx - vertex.x()) * (cx - vertex.x()) + (cy - vertex.y()) * (cy - vertex.y()) + (cz - vertex.z()) * (cz - vertex.z()));
			if (weight > 0) {
				sum += Math.min(strength, LENGTH) * weight;
				total += weight;
			}
		}
		return total == 0 ? DomeReach.FLOOR : sum / total;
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
		boolean outside = eye.length() > radius;
		for (Piece piece : pieces) {
			Vector3f middle = piece.middle;
			if (middle.y < height - 1)
				continue;
			Point[] shape = clip(piece.shape, point -> new Point(point.vertex, point.vertex.y() - height));
			boolean edge = piece.weakest < LIMIT + SWAY + EDGE;
			if (edge)
				shape = clip(shape, point -> new Point(point.vertex, point.energy - limitAt(point.vertex, now)));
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
			boolean covered = veiled || inner && outside;
			(covered ? behind : clear).add(shape);
			if (edge)
				(covered ? behindEdges : clearEdges).add(shape);
		}
		submit(context, pose, eye, behind, behindEdges, false, now, opacity);
		submit(context, pose, eye, clear, clearEdges, true, now, opacity);
	}

	private static void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, List<Point[]> shapes, List<Point[]> edges, boolean afterWater, double now, float opacity) {
		if (shapes.isEmpty())
			return;
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		LightSheets.submit(context, pose, LightSheets.SURFACE, 0, afterWater, (p, buffer) -> {
			for (Point[] shape : shapes)
				quads(shape, point -> surface(p, buffer, sprite, point, opacity));
		});
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, afterWater, (p, buffer) -> {
			for (Point[] shape : edges)
				quads(shape, point -> glow(p, buffer, eye, point, now));
		});
	}

	/** Lo que queda de un poligono donde el valor es positivo. */
	private static Point[] clip(Point[] shape, UnaryOperator<Point> value) {
		float[] values = new float[shape.length];
		boolean whole = true;
		for (int i = 0; i < shape.length; i++) {
			values[i] = value.apply(shape[i]).energy;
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
		int alpha = Math.round(255 * LightLook.alpha() * opacity * Math.clamp(MIN_ALPHA + (1 - MIN_ALPHA) * point.energy / (LENGTH - 1), 0, 1));
		buffer.addVertex(pose, p.x(), p.y(), p.z()).setColor(DomeRenderer.SHADE, DomeRenderer.SHADE, DomeRenderer.SHADE, alpha).setUv(sprite.getU(p.u()), sprite.getV(p.v())).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightSheets.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	/** El borde brilla, y el brillo va un poco por delante de la superficie, hacia quien mira. */
	private static void glow(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, Point point, double now) {
		DomeMesh.Vertex p = point.vertex;
		float scale = (eye.x - p.x()) * p.x() + (eye.y - p.y()) * p.y() + (eye.z - p.z()) * p.z() < 0 ? 0.999f : 1.001f;
		float near = Math.clamp(1 - (point.energy - limitAt(p, now)) / EDGE, 0, 1);
		LightSheets.glowing(buffer.addVertex(pose, p.x() * scale, p.y() * scale, p.z() * scale), pose, EDGE_ALPHA * near * near);
	}
}
