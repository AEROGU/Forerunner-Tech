package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3i;

import com.mojang.blaze3d.vertex.PoseStack;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.multiplayer.ClientLevel;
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

	/**
	 * @param distances lo que hay de cada esquina al bloque solido mas cercano
	 * @param left      lo que le queda ahi al campo, o null si tiene toda su fuerza
	 * @param power     lo fuerte que es ahi, de 0 a 1, o null igual que left
	 * @param side      si toca agua
	 */
	private record Piece(DomeMesh.Vertex[] corners, float[] distances, @Nullable float[] left, @Nullable float[] power, Vector3f middle, DomeWater.Side side) {
	}

	private DomeContact(List<Piece> pieces) {
		this.pieces = pieces;
	}

	static DomeContact of(ClientLevel level, DomeMesh mesh, DomeReach reach, DomeFade fade) {
		LongSet cells = new LongOpenHashSet();
		LongArrayList near = new LongArrayList();
		for (long solid : reach.solids()) {
			// El brillo sale del suelo y pasa por detras de una antorcha o de una valla.
			if (reach.isThin(solid))
				continue;
			near.clear();
			int x = BlockPos.getX(solid), y = BlockPos.getY(solid), z = BlockPos.getZ(solid);
			for (int side = 0; side < 27; side++) {
				long cell = BlockPos.asLong(x + side % 3 - 1, y + side / 3 % 3 - 1, z + side / 9 - 1);
				if (isLit(reach, fade, cell))
					near.add(cell);
			}
			if (near.isEmpty())
				continue;
			cells.addAll(near);
			cells.add(solid);
			// A dos bloques, solo los trozos que asoman hasta quedar a la altura del brillo.
			for (int side = 0; side < 125; side++) {
				int dx = side % 5 - 2, dy = side / 5 % 5 - 2, dz = side / 25 - 2;
				if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) < 2)
					continue;
				long cell = BlockPos.asLong(x + dx, y + dy, z + dz);
				if (!cells.contains(cell) && isLit(reach, fade, cell) && reachesGlow(mesh, cell, x, y, z))
					cells.add(cell);
			}
		}
		DomeCrossings.Water water = new DomeCrossings.Water(level, mesh.dome);
		List<Piece> pieces = new ArrayList<>();
		for (long cell : cells) {
			List<DomeMesh.Patch> patches = mesh.byCell.get(cell);
			if (patches == null)
				continue;
			boolean whole = DomeRenderer.isWhole(reach, cell);
			List<Vector3i> around = solidsNear(mesh.dome.center(), reach, cell), solids = new ArrayList<>();
			Target target = new Target(water, mesh, reach, fade.cells.contains(cell) ? fade : null, cell, pieces, solids, new HashMap<>());
			for (DomeMesh.Patch patch : patches) {
				solids.clear();
				for (Vector3i solid : around) {
					if (isAtGlow(patch, solid.x, solid.y, solid.z))
						solids.add(solid);
				}
				target.toSolid.clear();
				if (solids.isEmpty())
					continue;
				if (patch.shape().size() == 4 && patch.shape().get(0) == patch.corners()[0]) {
					float step = 1f / DIVISIONS;
					int row = DIVISIONS + 1;
					DomeMesh.Vertex[] points = new DomeMesh.Vertex[row * row];
					for (int i = 0; i < points.length; i++)
						points[i] = DomeRenderer.point(patch, i % row * step, i / row * step);
					for (int i = 0; i < DIVISIONS * DIVISIONS; i++) {
						int first = i / DIVISIONS * row + i % DIVISIONS;
						target.add(List.of(points[first], points[first + row], points[first + row + 1], points[first + 1]), whole);
					}
				} else {
					target.add(patch.shape(), whole);
				}
			}
		}
		return pieces.isEmpty() ? NONE : new DomeContact(pieces);
	}

	/** Si en esa posicion se ve la cupula: tiene campo, o la ocupa algo fino que lo tiene al lado. */
	private static boolean isLit(DomeReach reach, DomeFade fade, long cell) {
		if (reach.holds(cell) || fade.reaches(cell))
			return true;
		for (int side = 0; side < 27 && reach.isThin(cell); side++) {
			if (reach.holds(BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1)))
				return true;
		}
		return false;
	}

	/** Si algun trozo de esa posicion queda a la altura del brillo que sale de un bloque solido. */
	private static boolean reachesGlow(DomeMesh mesh, long cell, int x, int y, int z) {
		List<DomeMesh.Patch> patches = mesh.byCell.get(cell);
		if (patches == null)
			return false;
		x -= mesh.dome.center().getX();
		y -= mesh.dome.center().getY();
		z -= mesh.dome.center().getZ();
		for (DomeMesh.Patch patch : patches) {
			if (isAtGlow(patch, x, y, z))
				return true;
		}
		return false;
	}

	/** Si la caja que ocupa un trozo queda a la altura del brillo de ese bloque, relativo al centro. */
	private static boolean isAtGlow(DomeMesh.Patch patch, int x, int y, int z) {
		float x0 = Float.MAX_VALUE, y0 = x0, z0 = x0, x1 = -x0, y1 = x1, z1 = x1;
		for (DomeMesh.Vertex p : patch.shape()) {
			x0 = Math.min(x0, p.x());
			y0 = Math.min(y0, p.y());
			z0 = Math.min(z0, p.z());
			x1 = Math.max(x1, p.x());
			y1 = Math.max(y1, p.y());
			z1 = Math.max(z1, p.z());
		}
		float reach = 0.5f + HEIGHT + SWAY + CREST / 2;
		return x0 < x + reach && x1 > x - reach && y0 < y + reach && y1 > y - reach && z0 < z + reach && z1 > z - reach;
	}

	/** @param fade si esa posicion se dibuja debilitada; si no, null */
	private record Target(DomeCrossings.Water water, DomeMesh mesh, DomeReach reach, @Nullable DomeFade fade, long cell, List<Piece> pieces, List<Vector3i> solids, Map<DomeMesh.Vertex, Float> toSolid) {
		private void add(List<DomeMesh.Vertex> shape, boolean whole) {
			for (List<DomeMesh.Vertex> part : DomeRenderer.shown(mesh, reach, shape, whole, fade != null))
				DomeRenderer.quads(part, false, this::addQuad);
		}

		private void addQuad(DomeMesh.Vertex... corners) {
			float[] distances = new float[4], left = fade == null ? null : new float[4], power = fade == null ? null : new float[4];
			float nearest = Float.MAX_VALUE, farthest = 0;
			Vector3f middle = new Vector3f();
			for (int i = 0; i < 4; i++) {
				distances[i] = toSolid.computeIfAbsent(corners[i], p -> DomeContact.toSolid(solids, p));
				nearest = Math.min(nearest, distances[i]);
				farthest = Math.max(farthest, distances[i]);
				middle.add(corners[i].x() / 4, corners[i].y() / 4, corners[i].z() / 4);
			}
			// Lo que queda dentro del terreno no se ve.
			if (nearest >= HEIGHT + SWAY + CREST / 2 || farthest <= 0)
				return;
			float most = DomeFade.LEAST;
			for (int i = 0; left != null && i < 4; i++) {
				left[i] = fade.leftAt(cell, corners[i]);
				power[i] = fade.powerAt(cell, corners[i]);
				most = Math.max(most, left[i]);
			}
			if (left == null || most > DomeFade.LEAST)
				pieces.add(new Piece(corners, distances, left, power, middle, water.sideOf(cell, middle)));
		}
	}

	/** Los bloques solidos del borde del domo que hay alrededor de una posicion, relativos al centro. */
	private static List<Vector3i> solidsNear(BlockPos center, DomeReach reach, long cell) {
		List<Vector3i> solids = new ArrayList<>();
		for (int side = 0; side < 125; side++) {
			long near = BlockPos.offset(cell, side % 5 - 2, side / 5 % 5 - 2, side / 25 - 2);
			if (reach.isSolid(near) && !reach.isThin(near))
				solids.add(new Vector3i(BlockPos.getX(near) - center.getX(), BlockPos.getY(near) - center.getY(), BlockPos.getZ(near) - center.getZ()));
		}
		return solids;
	}

	/** Distancia de un punto al bloque solido mas cercano de esos, o 0 si esta dentro de el. */
	private static float toSolid(List<Vector3i> solids, DomeMesh.Vertex p) {
		int x = Math.round(p.x()), y = Math.round(p.y()), z = Math.round(p.z());
		double nearest = Double.MAX_VALUE;
		for (Vector3i solid : solids) {
			if (Math.abs(solid.x - x) > 1 || Math.abs(solid.y - y) > 1 || Math.abs(solid.z - z) > 1)
				continue;
			double dx = Math.max(0, Math.abs(p.x() - solid.x) - 0.5), dy = Math.max(0, Math.abs(p.y() - solid.y) - 0.5), dz = Math.max(0, Math.abs(p.z() - solid.z) - 0.5);
			nearest = Math.min(nearest, dx * dx + dy * dy + dz * dz);
		}
		return nearest == Double.MAX_VALUE ? 2 : (float) Math.sqrt(nearest);
	}

	/** @param height hasta donde ha bajado el campo que se esta formando */
	void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, int radius, boolean veiled, float height, double now) {
		if (pieces.isEmpty())
			return;
		DomeRenderer.submitGlow(context, pose, eye, radius, veiled, (p, buffer, side, strength) -> {
			for (Piece piece : pieces) {
				Vector3f middle = piece.middle;
				boolean inside = DomeRenderer.seenFromInside(middle, eye);
				if (middle.y < height || !side.test(inside, piece.side))
					continue;
				float a = strength * glowAt(piece, 0, now), b = strength * glowAt(piece, 1, now), c = strength * glowAt(piece, 2, now), d = strength * glowAt(piece, 3, now);
				if (a + b + c + d <= 0)
					continue;
				DomeMesh.Vertex[] v = piece.corners;
				if (inside) {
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
		// Junto a una pared el borde es vertical: tambien cambia con la altura.
		float height = heightAt(p.x() + 0.5 * p.y(), p.z() + 0.7 * p.y(), now);
		// Sube desde el suelo hasta la cresta, y ahi se corta.
		float distance = piece.distances[corner], rise = Math.clamp(distance / height, 0, 1);
		float share = piece.left == null ? 1 : piece.power[corner] * DomeFade.shareAt(p, piece.left[corner], now);
		return share * ALPHA * (BASE + (1 - BASE) * rise * rise) * Math.clamp((height + CREST / 2 - distance) / CREST, 0, 1);
	}
}
