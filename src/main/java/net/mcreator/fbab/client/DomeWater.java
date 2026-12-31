package net.mcreator.fbab.client;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeFieldBlock;

/**
 * El agua que un domo retiene fuera cuando dentro hay aire.
 *
 * El juego la acaba en caras cuadradas que atraviesan la cupula, y al ser las dos translucidas se tapan a
 * trozos. Ahi esas caras no se dibujan, y en su lugar el agua acaba en la misma curva que el campo.
 * Lo leen los hilos que construyen los chunks.
 */
@Environment(EnvType.CLIENT)
public final class DomeWater {
	/** Lo que oscurece el juego las caras de los lados. */
	private static final float SHADE = 0.8f;

	private static final float GAP = 0.006f;

	private DomeWater() {
	}

	/** Lo que toca un trozo de cupula. */
	enum Side {
		AIR, WATER,
		/** Agua por fuera y aire por dentro. */
		HELD;

		/** Si unos ojos lo ven a traves de la superficie del agua. */
		boolean isBehindWater(boolean outside, boolean eyeWet) {
			return (this == HELD ? outside : this == WATER) != eyeWet;
		}
	}

	/** Altura hasta la que el domo retiene agua en esa posicion, infinito si esta cubierta, o NaN si no la retiene. */
	static float heldTop(BlockGetter level, BlockPos field, Dome dome) {
		float top = ownTop(level, field, dome);
		if (!Float.isNaN(top) || !level.getBlockState(field).getFluidState().isEmpty())
			return top;
		// Los trozos de justo encima de la superficie tambien se meten un poco en el agua.
		BlockPos below = field.below();
		int dx = field.getX() - dome.center().getX(), dz = field.getZ() - dome.center().getZ();
		BlockPos inward = Math.abs(dx) >= Math.abs(dz) ? below.offset(-Integer.signum(dx), 0, 0) : below.offset(0, 0, -Integer.signum(dz));
		top = level.getBlockState(below).isSolidRender() || isFlooded(level, inward, dome) ? Float.NaN : ownTop(level, below, dome);
		return Float.isInfinite(top) ? Float.NaN : top;
	}

	private static float ownTop(BlockGetter level, BlockPos field, Dome dome) {
		BlockPos water = waterAt(level, field, dome);
		if (water == null)
			return Float.NaN;
		// Ahi no acaba el agua si encima esta el interior del domo, o campo seco que tambien la retiene.
		BlockPos above = water.above();
		BlockState state = level.getBlockState(above);
		boolean open = state.getFluidState().isEmpty() && (state.is(DomeContent.FIELD) ? waterAt(level, above, dome) == null : above.distSqr(dome.center()) > dome.radius() * dome.radius());
		return open ? water.getY() + level.getBlockState(water).getFluidState().getOwnHeight() : Float.POSITIVE_INFINITY;
	}

	/** Si el agua de esa posicion no dibuja esa cara, porque ahi la dibuja la cupula. */
	public static boolean hides(BlockGetter level, BlockPos pos, Direction face) {
		if (!DomeRenderer.hasDomes())
			return false;
		BlockPos next = pos.relative(face);
		BlockState own = level.getBlockState(pos), other = level.getBlockState(next);
		if (!own.is(DomeContent.FIELD) && !other.is(DomeContent.FIELD) || !other.getFluidState().isEmpty() || !own.getFluidState().is(FluidTags.WATER))
			return false;
		return own.is(DomeContent.FIELD) && hides(level, pos, face, DomeRenderer.domeAt(pos)) || other.is(DomeContent.FIELD) && hides(level, next, face, DomeRenderer.domeAt(next));
	}

	private static boolean hides(BlockGetter level, BlockPos field, Direction face, @Nullable Dome dome) {
		// La superficie de arriba se queda, salvo que el domo la tenga encima.
		if (dome == null)
			return false;
		float top = heldTop(level, field, dome);
		// En una posicion de campo, la superficie tambien se recorta por la curva.
		return !Float.isNaN(top) && (face != Direction.UP || Float.isInfinite(top) || level.getBlockState(field).getFluidState().is(FluidTags.WATER));
	}

	/** El agua que llega por fuera a esa posicion de campo, o null si no la hay o si dentro tambien hay agua. */
	@Nullable
	private static BlockPos waterAt(BlockGetter level, BlockPos field, Dome dome) {
		BlockPos inside = beside(level, field, dome, -1);
		if (inside == null || !level.getBlockState(inside).getFluidState().isEmpty())
			return null;
		BlockPos water = level.getBlockState(field).getFluidState().is(FluidTags.WATER) ? field : beside(level, field, dome, 1);
		return water != null && level.getBlockState(water).getFluidState().is(FluidTags.WATER) && !isFlooded(level, field, dome) ? water : null;
	}

	/** Si queda agua dentro del domo, junto a esa posicion y no mas arriba. */
	private static boolean isFlooded(BlockGetter level, BlockPos field, Dome dome) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < 18; i++) {
			BlockState state = level.getBlockState(pos.setWithOffset(field, i % 3 - 1, i / 9 - 1, i / 3 % 3 - 1));
			if (!state.getFluidState().isEmpty() && !state.is(DomeContent.FIELD) && pos.distSqr(dome.center()) < dome.radius() * dome.radius())
				return true;
		}
		return false;
	}

	/** El hueco sin campo que esta mas de frente hacia fuera (1) o hacia dentro (-1). */
	@Nullable
	private static BlockPos beside(BlockGetter level, BlockPos field, Dome dome, int way) {
		int x = field.getX() - dome.center().getX(), y = field.getY() - dome.center().getY(), z = field.getZ() - dome.center().getZ();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		BlockPos best = null;
		double most = 0.5 * Math.sqrt(x * x + y * y + z * z);
		for (int i = 0; i < 27; i++) {
			int dx = i % 3 - 1, dy = i / 3 % 3 - 1, dz = i / 9 - 1;
			double facing = way * (x * dx + y * dy + z * dz) / Math.sqrt(Math.max(1, dx * dx + dy * dy + dz * dz));
			if (facing <= most)
				continue;
			BlockState state = level.getBlockState(pos.setWithOffset(field, dx, dy, dz));
			if (state.is(DomeContent.FIELD) || state.isSolidRender())
				continue;
			most = facing;
			best = pos.immutable();
		}
		return best;
	}

	/**
	 * Dibuja el agua sobre los trozos de cupula de esa posicion. Solo se ve desde dentro.
	 * Comparte sus esquinas con la cupula: a la misma profundidad, ninguna de las dos tapa a la otra sea cual sea el orden.
	 * Si la cupula se dibuja aparte sus cuentas no son exactamente las mismas, y el agua va un pelo por detras.
	 */
	static void emit(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockPos cell, DomeMesh mesh, List<DomeMesh.Patch> patches) {
		float held = heldTop(level, cell, mesh.dome);
		if (Float.isNaN(held))
			return;
		BlockPos center = mesh.dome.center();
		float top = held - center.getY() - 0.5f;
		float x = center.getX() - pos.getX() + 0.5f, y = center.getY() - pos.getY() + 0.5f, z = center.getZ() - pos.getZ() + 0.5f;
		float scale = DomeRenderer.isApart(mesh, cell.asLong()) ? 1 + GAP / mesh.dome.radius() : 1;
		TextureAtlasSprite sprite = sprite();
		int tint = BiomeColors.getAverageWaterColor(level, pos);
		int color = 0xFF000000 | Math.round((tint >> 16 & 255) * SHADE) << 16 | Math.round((tint >> 8 & 255) * SHADE) << 8 | Math.round((tint & 255) * SHADE);
		for (DomeMesh.Patch patch : patches) {
			List<DomeMesh.Vertex> shape = Float.isFinite(top) ? DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, top)) : patch.shape();
			if (shape.size() < 3)
				continue;
			Direction face = Direction.getApproximateNearest(-patch.middle().x, -patch.middle().y, -patch.middle().z);
			DomeRenderer.quads(shape, true, (a, b, c, d) -> {
				DomeMesh.Vertex[] corners = {a, b, c, d};
				for (int i = 0; i < 4; i++) {
					DomeMesh.Vertex p = corners[i];
					emitter.pos(i, p.x() * scale + x, p.y() * scale + y, p.z() * scale + z).uv(i, sprite.getU(p.u()), sprite.getV(p.v())).color(i, color);
				}
				emitter.nominalFace(face).cullFace(null).chunkLayer(ChunkSectionLayer.TRANSLUCENT).ambientOcclusion(TriState.FALSE).shadeDirectionOverride(Direction.UP);
				DomeFieldBlock.drawUnlit(emitter::emit);
			});
		}
	}

	private static TextureAtlasSprite sprite() {
		return Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(Fluids.WATER.defaultFluidState()).stillMaterial().sprite();
	}

	/** La superficie del mar en una posicion de campo: solo lo que queda fuera de la cupula. */
	static void emitSurface(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos) {
		Dome dome = DomeRenderer.domeAt(pos);
		float held = dome == null ? Float.NaN : heldTop(level, pos, dome);
		if (!(held > pos.getY() && held <= pos.getY() + 1))
			return;
		int color = 0xFF000000 | BiomeColors.getAverageWaterColor(level, pos), dx = pos.getX() - dome.center().getX(), dz = pos.getZ() - dome.center().getZ();
		emitSurface(emitter, dome, pos, pos, held, color);
		// Una esquina de las posiciones de dentro tambien puede quedar fuera de la curva: la dibuja la que tienen al lado hacia fuera.
		BlockPos byX = pos.offset(-Integer.signum(dx), 0, 0), byZ = pos.offset(0, 0, -Integer.signum(dz));
		if (dx != 0 && Math.abs(dx) - 1 >= Math.abs(dz) && isDry(level, byX))
			emitSurface(emitter, dome, pos, byX, held, color);
		if (dz != 0 && Math.abs(dz) - 1 > Math.abs(dx) && isDry(level, byZ))
			emitSurface(emitter, dome, pos, byZ, held, color);
	}

	private static boolean isDry(BlockGetter level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.getFluidState().isEmpty() && !state.is(DomeContent.FIELD) && !state.isSolidRender();
	}

	private static void emitSurface(QuadEmitter emitter, Dome dome, BlockPos pos, BlockPos cell, float held, int color) {
		TextureAtlasSprite sprite = sprite();
		int cx = cell.getX() - dome.center().getX(), cy = cell.getY() - dome.center().getY(), cz = cell.getZ() - dome.center().getZ();
		float top = held - dome.center().getY() - 0.5f, x = cell.getX() - pos.getX() - cx + 0.5f, z = cell.getZ() - pos.getZ() - cz + 0.5f;
		float edge = (float) Math.sqrt(Math.max(0, dome.radius() * dome.radius() - top * top)), length = Math.max(1e-3f, (float) Math.sqrt(cx * cx + cz * cz));
		List<DomeMesh.Vertex> square = List.of(new DomeMesh.Vertex(cx - 0.5f, top, cz - 0.5f, 0, 0), new DomeMesh.Vertex(cx - 0.5f, top, cz + 0.5f, 0, 1), new DomeMesh.Vertex(cx + 0.5f, top, cz + 0.5f, 1, 1), new DomeMesh.Vertex(cx + 0.5f, top, cz - 0.5f, 1, 0));
		List<DomeMesh.Vertex> shape = DomeMesh.clip(square, new DomeMesh.Cut(-cx / length, 0, -cz / length, -edge));
		if (shape.size() < 3)
			return;
		for (boolean below : new boolean[]{false, true}) {
			DomeRenderer.quads(shape, below, (a, b, c, d) -> {
				DomeMesh.Vertex[] corners = {a, b, c, d};
				for (int i = 0; i < 4; i++) {
					DomeMesh.Vertex p = corners[i];
					emitter.pos(i, p.x() + x, p.y() - cy + 0.5f, p.z() + z).uv(i, sprite.getU(p.u()), sprite.getV(p.v())).color(i, color);
				}
				emitter.nominalFace(below ? Direction.DOWN : Direction.UP).cullFace(null).chunkLayer(ChunkSectionLayer.TRANSLUCENT).ambientOcclusion(TriState.FALSE).shadeDirectionOverride(Direction.UP);
				DomeFieldBlock.drawUnlit(emitter::emit);
			});
		}
	}

	/** Lo que se dibuja en una posicion depende del agua que haya hasta a dos bloques, y el juego solo rehace los que estan a uno. */
	public static void onBlockChanged(ClientLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
		DomeHeat.onBlockChanged(level, pos, oldState, newState);
		if (oldState.getFluidState().isEmpty() == newState.getFluidState().isEmpty() || !DomeRenderer.hasDomes() || DomeRenderer.domeAt(pos) == null)
			return;
		DomeRenderer.onWaterChanged(pos);
		level.setSectionRangeDirty(SectionPos.blockToSectionCoord(pos.getX() - 2), SectionPos.blockToSectionCoord(pos.getY() - 2), SectionPos.blockToSectionCoord(pos.getZ() - 2), SectionPos.blockToSectionCoord(pos.getX() + 2),
				SectionPos.blockToSectionCoord(pos.getY() + 2), SectionPos.blockToSectionCoord(pos.getZ() + 2));
	}
}
