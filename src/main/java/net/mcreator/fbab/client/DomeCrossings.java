package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FluidState;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeReach;
import net.mcreator.fbab.procedures.IsEmittedBlockProcedure;

/**
 * Los trozos de cupula que cruzan otra cosa translucida: la superficie del agua, un puente, una barrera
 * o un haz de energia. En la malla del chunk cada uno iria entero delante o detras de ella, y quedarian
 * muescas. Aqui se dibujan despues. En el agua, ademas, se parten por la superficie: lo que queda al
 * otro lado se dibuja antes que ella.
 */
@Environment(EnvType.CLIENT)
final class DomeCrossings {
	static final DomeCrossings NONE = new DomeCrossings(LongSet.of(), LongSet.of(), LongSet.of(), List.of());

	/** Posiciones cuyos trozos se dibujan aqui y no en los bloques. */
	final LongSet cells;
	/**
	 * Posiciones junto al agua en calma de las que aqui solo se dibuja la cara de fuera. La de dentro va en la malla del chunk:
	 * vista desde fuera tiene agua detras y la propia cupula delante, y no podria ir ni antes ni despues de ella.
	 */
	final LongSet outward;
	/** Posiciones del borde ocupadas por otra luz. */
	private final LongSet lights;
	private final List<Piece> pieces;

	/**
	 * @param surface altura del agua, desde el centro del domo
	 * @param side    1 si esta por encima del agua, -1 si esta por debajo y 0 si no la cruza
	 * @param outward si solo es la cara de fuera
	 * @param held    si el domo retiene ahi el agua: desde dentro no se ve a traves de ella
	 */
	private record Piece(List<DomeMesh.Vertex> shape, Vector3f middle, float surface, int side, boolean held, boolean outward) {
	}

	private DomeCrossings(LongSet cells, LongSet outward, LongSet lights, List<Piece> pieces) {
		this.cells = cells;
		this.outward = outward;
		this.lights = lights;
		this.pieces = pieces;
	}

	/** @param skipped posiciones donde el campo ya se dibuja debilitado */
	static DomeCrossings of(ClientLevel level, DomeMesh mesh, DomeReach reach, LongSet skipped) {
		LongSet cells = new LongOpenHashSet(), outward = new LongOpenHashSet(), lights = new LongOpenHashSet();
		List<Piece> pieces = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (long cell : reach.energy().keySet()) {
			if (reach.holds(cell) && IsEmittedBlockProcedure.execute(level.getBlockState(pos.set(cell))))
				lights.add(cell);
		}
		for (long light : lights) {
			for (int side = 0; side < 27; side++) {
				long cell = BlockPos.offset(light, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
				List<DomeMesh.Patch> patches = mesh.byCell.get(cell);
				if (patches != null && reach.holds(cell) && !skipped.contains(cell) && patches.stream().anyMatch(patch -> touches(mesh.dome.center(), patch.shape(), light)))
					cells.add(cell);
			}
		}
		boolean[] placed = new boolean[1];
		mesh.byCell.forEach((key, patches) -> {
			long cell = key;
			if (!reach.holds(cell) || skipped.contains(cell))
				return;
			float top = DomeWater.heldTop(level, pos.set(cell), mesh.dome);
			boolean held = !Float.isNaN(top);
			// Donde la esponja solo ha secado parte del borde, lo que parece la superficie no lo es.
			float surface = (held ? top : surfaceAt(level, pos.set(cell))) - mesh.dome.center().getY() - 0.5f;
			// Con el agua retenida la superficie queda toda fuera de la cupula, y en calma se parte por ella: en la malla del chunk van en su sitio.
			float calmTop = held ? Float.NaN : DomeWater.calmTop(level, BlockPos.of(cell), mesh.dome) - mesh.dome.center().getY() - 0.5f;
			boolean calm = !Float.isNaN(calmTop), fits = held || calm;
			placed[0] |= fits;
			if (calm && !cells.contains(cell)) {
				outward.add(cell);
				for (DomeMesh.Patch patch : patches) {
					add(pieces, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, -1, 0, -calmTop)), patch.middle(), calmTop, 1, false, true);
					add(pieces, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, calmTop)), patch.middle(), calmTop, -1, false, true);
				}
				return;
			}
			if (Float.isNaN(surface) || fits && !cells.contains(cell) || patches.stream().noneMatch(patch -> crosses(patch.shape(), surface))) {
				if (cells.contains(cell))
					patches.forEach(patch -> add(pieces, patch.shape(), patch.middle(), 0, 0, held, false));
				return;
			}
			cells.add(cell);
			for (DomeMesh.Patch patch : patches) {
				add(pieces, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, -1, 0, -surface)), patch.middle(), surface, 1, held, false);
				add(pieces, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, surface)), patch.middle(), surface, -1, held, false);
			}
		});
		// Con agua siempre es uno nuevo: asi se sabe que ha cambiado.
		return cells.isEmpty() && lights.isEmpty() && !placed[0] ? NONE : new DomeCrossings(cells, outward, lights, pieces);
	}

	private static void add(List<Piece> pieces, List<DomeMesh.Vertex> shape, Vector3f middle, float surface, int side, boolean held, boolean outward) {
		if (shape.size() >= 3)
			pieces.add(new Piece(shape, middle, surface, side, held, outward));
	}

	/** Si los chunks dibujan lo mismo con estos cruces que con otros. */
	boolean leavesSame(DomeCrossings other) {
		return cells.equals(other.cells) && outward.equals(other.outward);
	}

	/** Si se ha encendido o apagado otra luz en alguna de esas posiciones del borde, contadas desde una y dando la vuelta. */
	boolean isStale(ClientLevel level, Dome dome, DomeReach reach, long from, int count) {
		long[] shell = Dome.shell(dome.radius());
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < Math.min(count, shell.length); i++) {
			long cell = pos.set(shell[(int) ((from + i) % shell.length)]).move(dome.center()).asLong();
			if (reach.holds(cell) && level.isLoaded(pos) && IsEmittedBlockProcedure.execute(level.getBlockState(pos)) != lights.contains(cell))
				return true;
		}
		return false;
	}

	/** Si un trozo entra en el bloque de una luz. */
	private static boolean touches(BlockPos center, List<DomeMesh.Vertex> shape, long light) {
		float x0 = Float.MAX_VALUE, y0 = x0, z0 = x0, x1 = -x0, y1 = x1, z1 = x1;
		for (DomeMesh.Vertex p : shape) {
			x0 = Math.min(x0, p.x());
			y0 = Math.min(y0, p.y());
			z0 = Math.min(z0, p.z());
			x1 = Math.max(x1, p.x());
			y1 = Math.max(y1, p.y());
			z1 = Math.max(z1, p.z());
		}
		int x = BlockPos.getX(light) - center.getX(), y = BlockPos.getY(light) - center.getY(), z = BlockPos.getZ(light) - center.getZ();
		return x0 < x + 0.4f && x1 > x - 0.4f && y0 < y + 0.4f && y1 > y - 0.4f && z0 < z + 0.4f && z1 > z - 0.4f;
	}

	/** Altura de la superficie del agua en esa posicion o justo debajo, o NaN si no hay. */
	static float surfaceAt(ClientLevel level, BlockPos.MutableBlockPos pos) {
		FluidState fluid = level.getFluidState(pos);
		if (fluid.isEmpty()) {
			pos.move(0, -1, 0);
			fluid = level.getFluidState(pos);
			return fluid.isEmpty() ? Float.NaN : pos.getY() + fluid.getOwnHeight();
		}
		int y = pos.getY();
		return level.getFluidState(pos.move(0, 1, 0)).isEmpty() ? y + fluid.getOwnHeight() : Float.NaN;
	}

	/** Hasta donde llega el agua en cada posicion, para preguntarlo una sola vez por cada una. */
	static final class Water {
		private final ClientLevel level;
		private final Dome dome;
		private final BlockPos center;
		private final Long2FloatOpenHashMap surfaces = new Long2FloatOpenHashMap(), held = new Long2FloatOpenHashMap();
		private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

		Water(ClientLevel level, Dome dome) {
			this.level = level;
			this.dome = dome;
			center = dome.center();
			surfaces.defaultReturnValue(Float.NaN);
		}

		/** Lo que toca un punto de la cupula, relativo a su centro, de esa posicion de campo. */
		DomeWater.Side sideOf(long cell, Vector3f point) {
			float top = held.computeIfAbsent(cell, key -> DomeWater.heldTop(level, BlockPos.of(key), dome));
			if (center.getY() + 0.5f + point.y < top)
				return DomeWater.Side.HELD;
			return Float.isNaN(top) && covers(point) ? DomeWater.Side.WATER : DomeWater.Side.AIR;
		}

		/** Si un punto, relativo al centro del domo, esta dentro del agua. */
		private boolean covers(Vector3f point) {
			long cell = pos.set(center.getX() + Math.round(point.x), center.getY() + Math.round(point.y), center.getZ() + Math.round(point.z)).asLong();
			float surface = surfaces.get(cell);
			if (Float.isNaN(surface)) {
				FluidState fluid = level.getFluidState(pos);
				// Pegado al terreno, el bloque mas cercano es el suelo: vale el agua que tenga al lado.
				surface = fluid.isEmpty() ? surfaceBeside(level, pos) : pos.getY() + fluid.getHeight(level, pos);
				if (Float.isNaN(surface))
					surface = Float.NEGATIVE_INFINITY;
				surfaces.put(cell, surface);
			}
			return center.getY() + 0.5f + point.y < surface;
		}
	}

	/** Altura hasta la que llega el agua que toca un bloque por los lados o por encima, contando las esquinas, o NaN si no es solido o no la hay. */
	static float surfaceBeside(ClientLevel level, BlockPos.MutableBlockPos pos) {
		if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty())
			return Float.NaN;
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		float highest = Float.NaN;
		for (int side = 0; side < 18; side++) {
			int at = y + side / 9;
			FluidState fluid = level.getFluidState(pos.set(x + side % 3 - 1, at, z + side / 3 % 3 - 1));
			if (!fluid.isEmpty()) {
				float height = level.getFluidState(pos.move(0, 1, 0)).isEmpty() ? at + fluid.getOwnHeight() : at + 1;
				highest = Float.isNaN(highest) ? height : Math.max(highest, height);
			}
		}
		return highest;
	}

	static boolean crosses(List<DomeMesh.Vertex> shape, float surface) {
		boolean above = false, below = false;
		for (DomeMesh.Vertex p : shape) {
			above |= p.y() > surface;
			below |= p.y() < surface;
		}
		return above && below;
	}

	/** @param veiled si hay algo translucido delante de todo el domo */
	void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, int radius, boolean veiled) {
		if (pieces.isEmpty())
			return;
		boolean outside = eye.length() > radius;
		List<Piece> behind = new ArrayList<>(), clear = new ArrayList<>();
		for (Piece piece : pieces) {
			if (piece.outward && DomeRenderer.seenFromInside(piece.middle, eye))
				continue;
			boolean covered = veiled || outside && DomeRenderer.seenFromInside(piece.middle, eye) || piece.side != 0 && (outside || !piece.held) && eye.y > piece.surface != piece.side > 0;
			(covered ? behind : clear).add(piece);
		}
		submit(context, pose, eye, behind, false);
		submit(context, pose, eye, clear, true);
	}

	private static void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, List<Piece> pieces, boolean afterWater) {
		if (pieces.isEmpty())
			return;
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		LightSheets.submitSurface(context, pose, afterWater, (p, buffer) -> {
			for (Piece piece : pieces)
				DomeRenderer.quads(piece.shape, DomeRenderer.seenFromInside(piece.middle, eye), (a, b, c, d) -> DomeRenderer.surface(p, buffer, sprite, 255, a, b, c, d));
		});
	}
}
