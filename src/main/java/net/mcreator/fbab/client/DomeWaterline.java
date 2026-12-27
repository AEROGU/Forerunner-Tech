package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FluidState;

import net.mcreator.fbab.dome.DomeReach;

/**
 * Los trozos de cupula que cruzan la superficie del agua. En la malla del chunk cada uno iria entero
 * delante o detras del agua de su bloque, y en la orilla quedarian muescas. Aqui se parten por la
 * superficie: lo que queda al otro lado del agua se dibuja antes que ella, y lo de este lado, despues.
 */
@Environment(EnvType.CLIENT)
final class DomeWaterline {
	static final DomeWaterline NONE = new DomeWaterline(LongSet.of(), List.of());

	/** Posiciones cuyos trozos se dibujan aqui y no en los bloques. */
	final LongSet cells;
	private final List<Piece> pieces;

	/** @param surface altura del agua, desde el centro del domo */
	private record Piece(List<DomeMesh.Vertex> shape, Vector3f middle, float surface, boolean above) {
	}

	private DomeWaterline(LongSet cells, List<Piece> pieces) {
		this.cells = cells;
		this.pieces = pieces;
	}

	/** @param skipped posiciones donde el campo ya se dibuja debilitado */
	static DomeWaterline of(ClientLevel level, DomeMesh mesh, DomeReach reach, LongSet skipped) {
		LongSet cells = new LongOpenHashSet();
		List<Piece> pieces = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		mesh.byCell.forEach((key, patches) -> {
			long cell = key;
			if (!reach.holds(cell) || skipped.contains(cell))
				return;
			float surface = surfaceAt(level, pos.set(cell)) - mesh.dome.center().getY() - 0.5f;
			if (Float.isNaN(surface) || patches.stream().noneMatch(patch -> crosses(patch.shape(), surface)))
				return;
			cells.add(cell);
			for (DomeMesh.Patch patch : patches) {
				add(pieces, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, -1, 0, -surface)), patch.middle(), surface, true);
				add(pieces, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, surface)), patch.middle(), surface, false);
			}
		});
		return cells.isEmpty() ? NONE : new DomeWaterline(cells, pieces);
	}

	private static void add(List<Piece> pieces, List<DomeMesh.Vertex> shape, Vector3f middle, float surface, boolean above) {
		if (shape.size() >= 3)
			pieces.add(new Piece(shape, middle, surface, above));
	}

	/** Altura de la superficie del agua en esa posicion o justo debajo, o NaN si no hay. */
	private static float surfaceAt(ClientLevel level, BlockPos.MutableBlockPos pos) {
		FluidState fluid = level.getFluidState(pos);
		if (fluid.isEmpty()) {
			pos.move(0, -1, 0);
			fluid = level.getFluidState(pos);
			return fluid.isEmpty() ? Float.NaN : pos.getY() + fluid.getOwnHeight();
		}
		int y = pos.getY();
		return level.getFluidState(pos.move(0, 1, 0)).isEmpty() ? y + fluid.getOwnHeight() : Float.NaN;
	}

	private static boolean crosses(List<DomeMesh.Vertex> shape, float surface) {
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
			boolean covered = veiled || outside && DomeRenderer.seenFromInside(piece.middle, eye) || eye.y > piece.surface != piece.above;
			(covered ? behind : clear).add(piece);
		}
		submit(context, pose, eye, behind, false);
		submit(context, pose, eye, clear, true);
	}

	private static void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, List<Piece> pieces, boolean afterWater) {
		if (pieces.isEmpty())
			return;
		TextureAtlasSprite sprite = LightSheets.sprite("light_section_animated");
		LightSheets.submit(context, pose, LightSheets.SURFACE, 0, afterWater, (p, buffer) -> {
			for (Piece piece : pieces)
				DomeRenderer.quads(piece.shape, DomeRenderer.seenFromInside(piece.middle, eye), (a, b, c, d) -> DomeRenderer.surface(p, buffer, sprite, 255, a, b, c, d));
		});
	}
}
