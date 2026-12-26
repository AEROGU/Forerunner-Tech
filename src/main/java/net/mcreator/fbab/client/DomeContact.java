package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.dome.DomeReach;

/**
 * El borde de una cupula donde toca el terreno: un brillo leve, de menos de un bloque, que sube y
 * baja como el agua en una orilla. El campo llega ahi con toda su fuerza, asi que no se abre.
 */
@Environment(EnvType.CLIENT)
final class DomeContact {
	static final DomeContact NONE = new DomeContact(List.of());
	/** Brillo en la cresta, parte de el que hay a ras de suelo y grosor de la cresta. */
	static final float ALPHA = 0.6f, BASE = 0.45f, CREST = 0.3f;
	/** Altura media del brillo, en bloques, y cuanto varia. */
	private static final float HEIGHT = 0.6f, SWAY = 0.4f;
	private static final int DIVISIONS = 4;

	private final List<Piece> pieces;

	/** @param distances lo que hay de cada esquina al bloque solido mas cercano */
	private record Piece(DomeMesh.Vertex[] corners, float[] distances, Vector3f middle) {
	}

	private DomeContact(List<Piece> pieces) {
		this.pieces = pieces;
	}

	/** @param skipped posiciones donde el campo ya se dibuja debilitado */
	static DomeContact of(DomeMesh mesh, DomeReach reach, LongSet skipped) {
		LongSet cells = new LongOpenHashSet();
		LongArrayList near = new LongArrayList();
		for (long solid : reach.solids()) {
			near.clear();
			int x = BlockPos.getX(solid), y = BlockPos.getY(solid), z = BlockPos.getZ(solid);
			for (int side = 0; side < 27; side++) {
				long cell = BlockPos.asLong(x + side % 3 - 1, y + side / 3 % 3 - 1, z + side / 9 - 1);
				if (reach.holds(cell) && !skipped.contains(cell))
					near.add(cell);
			}
			if (!near.isEmpty()) {
				cells.addAll(near);
				cells.add(solid);
			}
		}
		List<Piece> pieces = new ArrayList<>();
		for (long cell : cells) {
			List<DomeMesh.Patch> patches = skipped.contains(cell) ? null : mesh.byCell.get(cell);
			if (patches == null)
				continue;
			boolean whole = DomeRenderer.isWhole(reach, cell);
			for (DomeMesh.Patch patch : patches) {
				if (patch.shape().size() == 4 && patch.shape().get(0) == patch.corners()[0]) {
					float step = 1f / DIVISIONS;
					for (int i = 0; i < DIVISIONS * DIVISIONS; i++) {
						float u = i % DIVISIONS * step, v = i / DIVISIONS * step;
						add(pieces, mesh, reach, List.of(DomeRenderer.point(patch, u, v), DomeRenderer.point(patch, u, v + step), DomeRenderer.point(patch, u + step, v + step), DomeRenderer.point(patch, u + step, v)), whole);
					}
				} else {
					add(pieces, mesh, reach, patch.shape(), whole);
				}
			}
		}
		return pieces.isEmpty() ? NONE : new DomeContact(pieces);
	}

	private static void add(List<Piece> pieces, DomeMesh mesh, DomeReach reach, List<DomeMesh.Vertex> shape, boolean whole) {
		for (List<DomeMesh.Vertex> part : DomeRenderer.shown(mesh, reach, shape, whole))
			DomeRenderer.quads(part, false, (a, b, c, d) -> addQuad(pieces, mesh, reach, a, b, c, d));
	}

	private static void addQuad(List<Piece> pieces, DomeMesh mesh, DomeReach reach, DomeMesh.Vertex... corners) {
		float[] distances = new float[4];
		float nearest = Float.MAX_VALUE, farthest = 0;
		Vector3f middle = new Vector3f();
		for (int i = 0; i < 4; i++) {
			distances[i] = toSolid(mesh.dome.center(), reach, corners[i]);
			nearest = Math.min(nearest, distances[i]);
			farthest = Math.max(farthest, distances[i]);
			middle.add(corners[i].x() / 4, corners[i].y() / 4, corners[i].z() / 4);
		}
		// Lo que queda dentro del terreno no se ve.
		if (nearest < HEIGHT + SWAY + CREST / 2 && farthest > 0)
			pieces.add(new Piece(corners, distances, middle));
	}

	/** Distancia de un punto al bloque solido mas cercano del borde del domo, o 0 si esta dentro de el. */
	private static float toSolid(BlockPos center, DomeReach reach, DomeMesh.Vertex p) {
		int x = Math.round(p.x()), y = Math.round(p.y()), z = Math.round(p.z());
		double nearest = Double.MAX_VALUE;
		for (int side = 0; side < 27; side++) {
			int cx = x + side % 3 - 1, cy = y + side / 3 % 3 - 1, cz = z + side / 9 - 1;
			if (!reach.isSolid(BlockPos.asLong(center.getX() + cx, center.getY() + cy, center.getZ() + cz)))
				continue;
			double dx = Math.max(0, Math.abs(p.x() - cx) - 0.5), dy = Math.max(0, Math.abs(p.y() - cy) - 0.5), dz = Math.max(0, Math.abs(p.z() - cz) - 0.5);
			nearest = Math.min(nearest, dx * dx + dy * dy + dz * dz);
		}
		return nearest == Double.MAX_VALUE ? 2 : (float) Math.sqrt(nearest);
	}

	/** @param height hasta donde ha bajado el campo que se esta formando */
	void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, float height, double now) {
		if (pieces.isEmpty())
			return;
		context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), (p, buffer) -> {
			for (Piece piece : pieces) {
				Vector3f middle = piece.middle;
				if (middle.y < height)
					continue;
				float a = glowAt(piece, 0, now), b = glowAt(piece, 1, now), c = glowAt(piece, 2, now), d = glowAt(piece, 3, now);
				if (a + b + c + d <= 0)
					continue;
				DomeMesh.Vertex[] v = piece.corners;
				if ((eye.x - middle.x) * middle.x + (eye.y - middle.y) * middle.y + (eye.z - middle.z) * middle.z < 0) {
					DomeRenderer.glow(p, buffer, true, d, c, b, a, v[3], v[2], v[1], v[0]);
				} else {
					DomeRenderer.glow(p, buffer, false, a, b, c, d, v[0], v[1], v[2], v[3]);
				}
			}
		});
	}

	/** Hasta donde sube el brillo en ese punto. */
	static float heightAt(double x, double z, double now) {
		double waves = Math.sin(1.7 * x + 1.3 * z + now * 0.16) + Math.sin(2.2 * z - 1.2 * x - now * 0.12);
		return (float) (HEIGHT + SWAY * 0.5 * waves);
	}

	private static float glowAt(Piece piece, int corner, double now) {
		DomeMesh.Vertex p = piece.corners[corner];
		float height = heightAt(p.x(), p.z(), now);
		// Sube desde el suelo hasta la cresta, y ahi se corta.
		float distance = piece.distances[corner], rise = Math.clamp(distance / height, 0, 1);
		return ALPHA * (BASE + (1 - BASE) * rise * rise) * Math.clamp((height + CREST / 2 - distance) / CREST, 0, 1);
	}
}
