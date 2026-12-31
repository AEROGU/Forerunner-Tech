package net.mcreator.fbab.client;

import java.util.ArrayList;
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
import net.minecraft.world.level.material.FluidState;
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
		return open ? surfaceOf(level, water) : Float.POSITIVE_INFINITY;
	}

	/**
	 * Altura de la superficie del agua que cruza la cupula en esa posicion, con agua dentro y fuera, o NaN si no la hay.
	 * Solo si esta en calma: si corre o acaba al lado, su superficie esta inclinada y se queda la del juego.
	 */
	static float calmTop(BlockGetter level, BlockPos field, Dome dome) {
		BlockPos water = level.getBlockState(field).getFluidState().isEmpty() ? field.below() : field;
		return isCalm(level, water) && Float.isNaN(heldTop(level, field, dome)) ? levelTop(level, water) : Float.NaN;
	}

	/** Altura del agua de esa posicion si su superficie es horizontal, o NaN. */
	private static float levelTop(BlockGetter level, BlockPos water) {
		if (!isCalm(level, water))
			return Float.NaN;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < 9; i++) {
			if (i != 4 && !isCalm(level, pos.setWithOffset(water, i % 3 - 1, 0, i / 3 - 1)) && !level.getBlockState(pos).isSolidRender())
				return Float.NaN;
		}
		return surfaceOf(level, water);
	}

	/** Donde dibuja el juego la superficie: un pelo por debajo de la altura del agua. */
	private static float surfaceOf(BlockGetter level, BlockPos water) {
		return water.getY() + level.getBlockState(water).getFluidState().getOwnHeight() - 0.001f;
	}

	private static boolean isCalm(BlockGetter level, BlockPos pos) {
		FluidState fluid = level.getBlockState(pos).getFluidState();
		return fluid.is(FluidTags.WATER) && fluid.isSource() && level.getBlockState(pos.above()).getFluidState().isEmpty();
	}

	/**
	 * La posicion de campo que dibuja la superficie de un agua que no es campo pero que la cupula roza, o null si la dibuja el juego.
	 * Es la que tiene al lado hacia la cupula: hacia dentro si esta fuera, y al reves.
	 */
	@Nullable
	private static BlockPos ownerOf(BlockGetter level, BlockPos water, Dome dome) {
		int dx = water.getX() - dome.center().getX(), dz = water.getZ() - dome.center().getZ();
		float top = levelTop(level, water);
		if (Float.isNaN(top))
			return null;
		double length = Math.sqrt(dx * dx + dz * dz), away = length - edge(dome, top - dome.center().getY() - 0.5f);
		// Lo que ocupa el bloque a cada lado de su centro, en la direccion que va al centro del domo.
		if (length == 0 || Math.abs(away) >= (Math.abs(dx) + Math.abs(dz)) / length / 2)
			return null;
		int way = away > 0 ? -1 : 1, sx = way * Integer.signum(dx), sz = way * Integer.signum(dz);
		boolean alongX = Math.abs(dx) >= Math.abs(dz);
		BlockPos[] owners = {alongX ? water.offset(sx, 0, 0) : water.offset(0, 0, sz), alongX ? water.offset(0, 0, sz) : water.offset(sx, 0, 0), water.offset(sx, 0, sz), water.offset(-sx, 0, sz), water.offset(sx, 0, -sz)};
		// Mejor una de su misma seccion: el juego las ordena por separado.
		for (int i = 0; i < owners.length * 2; i++) {
			BlockPos owner = owners[i % owners.length];
			if (i < owners.length != isSameColumn(owner, water.getX(), water.getZ()))
				continue;
			if (level.getBlockState(owner).is(DomeContent.FIELD) && dome.equals(DomeRenderer.domeAt(owner)) && drawnTop(level, owner, dome) == top)
				return owner;
		}
		return null;
	}

	/** Altura de la superficie que dibuja esa posicion de campo, o NaN si no dibuja ninguna. */
	private static float drawnTop(BlockGetter level, BlockPos field, Dome dome) {
		float held = heldTop(level, field, dome);
		if (Float.isNaN(held))
			return level.getBlockState(field).getFluidState().isEmpty() ? Float.NaN : calmTop(level, field, dome);
		return held > field.getY() && held <= field.getY() + 1 ? held : Float.NaN;
	}

	/**
	 * Un trozo de cupula, partido por los bordes de los bloques si esta junto a la superficie del agua. El juego ordena cada cara
	 * por su centro: contra las esquinas de agua que deja la curva, uno entero quedaria a veces delante y a veces detras.
	 *
	 * @param cell la posicion del trozo
	 */
	static List<List<DomeMesh.Vertex>> columns(BlockGetter level, BlockPos cell, Dome dome, List<DomeMesh.Vertex> shape) {
		if (shape.size() < 3)
			return List.of();
		float top = splitTop(level, cell, dome);
		if (!Float.isFinite(top) && !Float.isFinite(splitTop(level, cell.above(), dome)))
			return List.of(shape);
		List<List<DomeMesh.Vertex>> pieces = new ArrayList<>();
		float x0 = Float.MAX_VALUE, z0 = x0, x1 = -x0, z1 = x1;
		for (DomeMesh.Vertex p : shape) {
			x0 = Math.min(x0, p.x());
			z0 = Math.min(z0, p.z());
			x1 = Math.max(x1, p.x());
			z1 = Math.max(z1, p.z());
		}
		for (int x = Math.round(x0); x <= Math.round(x1); x++) {
			List<DomeMesh.Vertex> slice = DomeMesh.clip(DomeMesh.clip(shape, new DomeMesh.Cut(1, 0, 0, x + 0.5f)), new DomeMesh.Cut(-1, 0, 0, 0.5f - x));
			for (int z = Math.round(z0); z <= Math.round(z1) && slice.size() >= 3; z++) {
				List<DomeMesh.Vertex> piece = DomeMesh.clip(DomeMesh.clip(slice, new DomeMesh.Cut(0, 0, 1, z + 0.5f)), new DomeMesh.Cut(0, 0, -1, 0.5f - z));
				if (piece.size() >= 3)
					pieces.add(piece);
			}
		}
		return pieces;
	}

	/** Si esa posicion esta en la seccion de esas coordenadas, sin contar la altura. */
	private static boolean isSameColumn(BlockPos pos, int x, int z) {
		return pos.getX() >> 4 == x >> 4 && pos.getZ() >> 4 == z >> 4;
	}

	/** Si los trozos de esa posicion estan junto a la superficie de un agua en calma. */
	static boolean isByCalm(BlockGetter level, BlockPos cell, Dome dome) {
		return !Float.isNaN(calmTop(level, cell, dome)) || !Float.isNaN(calmTop(level, cell.above(), dome));
	}

	/**
	 * La posicion de campo que dibuja una pieza de cupula partida por columns: la suya, salvo que la pieza caiga en la seccion de al
	 * lado. El juego ordena cada seccion por separado, y la pieza tiene que ir con el agua que toca.
	 */
	static BlockPos drawerOf(BlockGetter level, BlockPos cell, Dome dome, List<DomeMesh.Vertex> piece) {
		float px = 0, py = 0, pz = 0;
		for (DomeMesh.Vertex p : piece) {
			px += p.x() / piece.size();
			py += p.y() / piece.size();
			pz += p.z() / piece.size();
		}
		int x = dome.center().getX() + Math.round(px), y = dome.center().getY() + Math.round(py), z = dome.center().getZ() + Math.round(pz);
		if (isSameColumn(cell, x, z) || !isByCalm(level, cell, dome))
			return cell;
		BlockPos best = cell;
		double nearest = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(x - 1, y - 1, z - 1, x + 1, y + 1, z + 1)) {
			double distance = pos.distToCenterSqr(dome.center().getX() + px + 0.5, dome.center().getY() + py + 0.5, dome.center().getZ() + pz + 0.5);
			if (distance < nearest && isSameColumn(pos, x, z) && level.getBlockState(pos).is(DomeContent.FIELD)) {
				nearest = distance;
				best = pos.immutable();
			}
		}
		return best;
	}

	/** Radio del corte de la cupula a esa altura, contada desde su centro. */
	private static float edge(Dome dome, float top) {
		return (float) Math.sqrt(Math.max(0, dome.radius() * dome.radius() - top * top));
	}

	/** Altura a la que se parten los trozos de cupula de esa posicion para ir en la malla del chunk con el agua, o NaN si ahi no se puede. */
	static float splitTop(BlockGetter level, BlockPos field, Dome dome) {
		float held = heldTop(level, field, dome);
		return Float.isNaN(held) ? calmTop(level, field, dome) : held;
	}

	/** Si el agua de esa posicion no dibuja esa cara, porque ahi la dibuja la cupula. */
	public static boolean hides(BlockGetter level, BlockPos pos, Direction face) {
		if (!DomeRenderer.hasDomes())
			return false;
		BlockPos next = pos.relative(face);
		BlockState own = level.getBlockState(pos), other = level.getBlockState(next);
		if (face == Direction.UP && !own.is(DomeContent.FIELD) && own.getFluidState().is(FluidTags.WATER) && other.getFluidState().isEmpty()) {
			Dome near = DomeRenderer.domeAt(pos);
			if (near != null && ownerOf(level, pos, near) != null)
				return true;
		}
		if (!own.is(DomeContent.FIELD) && !other.is(DomeContent.FIELD) || !other.getFluidState().isEmpty() || !own.getFluidState().is(FluidTags.WATER))
			return false;
		Dome dome = own.is(DomeContent.FIELD) ? DomeRenderer.domeAt(pos) : null;
		if (dome != null && face == Direction.UP && !Float.isNaN(calmTop(level, pos, dome)))
			return true;
		return hides(level, pos, face, dome) || other.is(DomeContent.FIELD) && hides(level, next, face, DomeRenderer.domeAt(next));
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
			Direction face = Direction.getApproximateNearest(-patch.middle().x, -patch.middle().y, -patch.middle().z);
			for (List<DomeMesh.Vertex> piece : columns(level, cell, mesh.dome, shape)) {
				DomeRenderer.quads(piece, true, (a, b, c, d) -> {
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
	}

	private static TextureAtlasSprite sprite() {
		return Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(Fluids.WATER.defaultFluidState()).stillMaterial().sprite();
	}

	/**
	 * La superficie del mar en una posicion de campo: solo lo que queda fuera de la cupula o, si dentro tambien hay agua,
	 * las dos partes por separado. Entera no estaria ni delante ni detras de la cupula, y quedarian muescas.
	 */
	static void emitSurface(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos) {
		Dome dome = DomeRenderer.domeAt(pos);
		if (dome == null)
			return;
		if (!level.getBlockState(pos).getFluidState().isEmpty()) {
			float calm = calmTop(level, pos, dome);
			if (!Float.isNaN(calm)) {
				int tint = 0xFF000000 | BiomeColors.getAverageWaterColor(level, pos);
				emitSurface(emitter, dome, pos, pos, calm, tint, false);
				emitSurface(emitter, dome, pos, pos, calm, tint, true);
				emitOwned(emitter, level, dome, pos, calm, tint, true);
				return;
			}
		}
		float held = heldTop(level, pos, dome);
		if (!(held > pos.getY() && held <= pos.getY() + 1))
			return;
		int color = 0xFF000000 | BiomeColors.getAverageWaterColor(level, pos), dx = pos.getX() - dome.center().getX(), dz = pos.getZ() - dome.center().getZ();
		emitSurface(emitter, dome, pos, pos, held, color, false);
		// Una esquina de las posiciones de dentro tambien puede quedar fuera de la curva: la dibuja la que tienen al lado hacia fuera.
		BlockPos byX = pos.offset(-Integer.signum(dx), 0, 0), byZ = pos.offset(0, 0, -Integer.signum(dz));
		if (dx != 0 && Math.abs(dx) - 1 >= Math.abs(dz) && isDry(level, byX))
			emitSurface(emitter, dome, pos, byX, held, color, false);
		if (dz != 0 && Math.abs(dz) - 1 > Math.abs(dx) && isDry(level, byZ))
			emitSurface(emitter, dome, pos, byZ, held, color, false);
		emitOwned(emitter, level, dome, pos, held, color, false);
	}

	/** La superficie de las posiciones de al lado que no son campo y que la cupula roza. */
	private static void emitOwned(QuadEmitter emitter, BlockAndTintGetter level, Dome dome, BlockPos pos, float top, int color, boolean inner) {
		for (int i = 0; i < 9; i++) {
			BlockPos near = pos.offset(i % 3 - 1, 0, i / 3 - 1);
			if (i == 4 || level.getBlockState(near).is(DomeContent.FIELD) || !dome.equals(DomeRenderer.domeAt(near)) || !pos.equals(ownerOf(level, near, dome)))
				continue;
			emitSurface(emitter, dome, pos, near, top, color, false);
			if (inner)
				emitSurface(emitter, dome, pos, near, top, color, true);
		}
	}

	private static boolean isDry(BlockGetter level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.getFluidState().isEmpty() && !state.is(DomeContent.FIELD) && !state.isSolidRender();
	}

	/** @param inner si es la parte que queda dentro de la cupula */
	private static void emitSurface(QuadEmitter emitter, Dome dome, BlockPos pos, BlockPos cell, float held, int color, boolean inner) {
		TextureAtlasSprite sprite = sprite();
		int cx = cell.getX() - dome.center().getX(), cy = cell.getY() - dome.center().getY(), cz = cell.getZ() - dome.center().getZ();
		float top = held - dome.center().getY() - 0.5f, x = cell.getX() - pos.getX() - cx + 0.5f, z = cell.getZ() - pos.getZ() - cz + 0.5f;
		float edge = edge(dome, top), length = Math.max(1e-3f, (float) Math.sqrt(cx * cx + cz * cz));
		// Un pelo mas grande que el bloque: sus esquinas no son las del agua de al lado, y se colarian puntos entre las dos.
		float half = 0.5005f;
		List<DomeMesh.Vertex> square = List.of(new DomeMesh.Vertex(cx - half, top, cz - half, 0, 0), new DomeMesh.Vertex(cx - half, top, cz + half, 0, 1), new DomeMesh.Vertex(cx + half, top, cz + half, 1, 1), new DomeMesh.Vertex(cx + half, top, cz - half, 1, 0));
		List<DomeMesh.Cut> cuts = waterline(dome, cell, top);
		// Sin cupula en ese bloque, por el circulo que le tocaria.
		if (cuts.isEmpty())
			cuts = List.of(new DomeMesh.Cut(cx / length, 0, cz / length, edge));
		List<DomeMesh.Vertex> rest = square;
		for (DomeMesh.Cut cut : cuts) {
			if (!inner)
				emitSurface(emitter, sprite, DomeMesh.clip(rest, new DomeMesh.Cut(-cut.x(), 0, -cut.z(), -cut.limit())), x, 0.5f - cy, z, color, cx, cz);
			rest = DomeMesh.clip(rest, cut);
			if (rest.size() < 3)
				return;
		}
		if (inner)
			emitSurface(emitter, sprite, rest, x, 0.5f - cy, z, color, -cx, -cz);
	}

	/** Los planos por los que la cupula corta el agua en un bloque: uno por cada trozo que pasa por el. Dentro queda lo que cumple todos. */
	private static List<DomeMesh.Cut> waterline(Dome dome, BlockPos cell, float top) {
		DomeMesh mesh = DomeRenderer.meshOf(dome);
		if (mesh == null)
			return List.of();
		int cx = cell.getX() - dome.center().getX(), cz = cell.getZ() - dome.center().getZ();
		List<DomeMesh.Cut> cuts = new ArrayList<>();
		for (BlockPos near : BlockPos.betweenClosed(cell.offset(-2, -1, -2), cell.offset(2, 2, 2))) {
			for (DomeMesh.Patch patch : mesh.byCell.getOrDefault(near.asLong(), List.of())) {
				if (!DomeCrossings.crosses(patch.shape(), top))
					continue;
				List<DomeMesh.Vertex> below = DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, top)), line = new ArrayList<>();
				for (DomeMesh.Vertex p : below) {
					if (Math.abs(p.y() - top) < 1e-4f)
						line.add(p);
				}
				if (line.size() < 2)
					continue;
				DomeMesh.Vertex a = line.getFirst(), b = line.getLast();
				float nx = b.z() - a.z(), nz = a.x() - b.x(), size = (float) Math.sqrt(nx * nx + nz * nz);
				if (size < 1e-3f || !passes(a, b, cx, cz))
					continue;
				if (nx * (a.x() + b.x()) + nz * (a.z() + b.z()) < 0)
					size = -size;
				cuts.add(new DomeMesh.Cut(nx / size, 0, nz / size, (nx * a.x() + nz * a.z()) / size));
			}
		}
		return cuts;
	}

	/** Si un segmento horizontal entra en la columna de ese bloque. */
	private static boolean passes(DomeMesh.Vertex a, DomeMesh.Vertex b, int cx, int cz) {
		float from = 0, to = 1;
		float[][] axes = {{a.x() - cx, b.x() - a.x()}, {a.z() - cz, b.z() - a.z()}};
		for (float[] axis : axes) {
			if (Math.abs(axis[1]) < 1e-6f) {
				if (Math.abs(axis[0]) > 0.5f)
					return false;
				continue;
			}
			float t0 = (-0.5f - axis[0]) / axis[1], t1 = (0.5f - axis[0]) / axis[1];
			from = Math.max(from, Math.min(t0, t1));
			to = Math.min(to, Math.max(t0, t1));
		}
		return to - from > 1e-4f;
	}

	/** @param awayX hacia donde se aleja de la cupula */
	private static void emitSurface(QuadEmitter emitter, TextureAtlasSprite sprite, List<DomeMesh.Vertex> shape, float x, float y, float z, int color, int awayX, int awayZ) {
		if (shape.size() < 3)
			return;
		for (boolean below : new boolean[]{false, true}) {
			DomeRenderer.quads(leading(shape, below, awayX, awayZ), below, (a, b, c, d) -> {
				DomeMesh.Vertex[] corners = {a, b, c, d};
				for (int i = 0; i < 4; i++) {
					DomeMesh.Vertex p = corners[i];
					emitter.pos(i, p.x() + x, p.y() + y, p.z() + z).uv(i, sprite.getU(p.u()), sprite.getV(p.v())).color(i, color);
				}
				emitter.nominalFace(below ? Direction.DOWN : Direction.UP).cullFace(null).chunkLayer(ChunkSectionLayer.TRANSLUCENT).ambientOcclusion(TriState.FALSE).shadeDirectionOverride(Direction.UP);
				DomeFieldBlock.drawUnlit(emitter::emit);
			});
		}
	}

	/**
	 * La misma pieza empezando por el vertice que la aleja mas de la cupula: el juego la ordena por el punto medio entre el primero
	 * y el tercero, y en una esquina pequena ese punto puede caer en la propia curva.
	 */
	private static List<DomeMesh.Vertex> leading(List<DomeMesh.Vertex> shape, boolean reversed, int x, int z) {
		int size = shape.size(), best = 0;
		if (size > 4)
			return shape;
		float most = Float.NEGATIVE_INFINITY;
		for (int i = 0; i < size; i++) {
			// Un triangulo repite el ultimo, y al reves empieza por el.
			DomeMesh.Vertex first = shape.get(reversed ? (i + size - 1) % size : i), third = shape.get(reversed ? (i + 1) % size : (i + 2) % size);
			float away = (first.x() + third.x()) * x + (first.z() + third.z()) * z;
			if (away > most) {
				most = away;
				best = i;
			}
		}
		List<DomeMesh.Vertex> result = new ArrayList<>(shape.subList(best, size));
		result.addAll(shape.subList(0, best));
		return result;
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
