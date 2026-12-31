package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.mcreator.fbab.compat.QuadEmitter;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

import net.mcreator.fbab.dome.DomeContent;

/** Cada bloque de campo dibuja en la malla del chunk los trozos de cupula que le tocan. */
final class DomeFieldModel extends BakedModelWrapper<BakedModel> {
	/** Donde esta el bloque que se dibuja: aqui el modelo no lo recibe al pedirle las caras. */
	private record Place(BlockAndTintGetter level, BlockPos pos) {
	}

	private static final ModelProperty<Place> PLACE = new ModelProperty<>();
	private static final ChunkRenderTypeSet LAYERS = ChunkRenderTypeSet.of(RenderType.translucent());

	DomeFieldModel(BakedModel model) {
		super(model);
	}

	@Override
	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		return data.derive().with(PLACE, new Place(level, pos.immutable())).build();
	}

	@Override
	public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
		return LAYERS;
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType layer) {
		Place place = data.get(PLACE);
		if (side != null || place == null)
			return List.of();
		List<BakedQuad> quads = new ArrayList<>();
		emitQuads(new QuadEmitter(quads, getParticleIcon()), place.level, place.pos);
		return quads;
	}

	private void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos) {
		DomeWater.emitSurface(emitter, level, pos);
		DomeRenderer.forEachCell(pos, (mesh, patches) -> DomeWater.emit(emitter, level, pos, pos, mesh, patches));
		DomeRenderer.forEachPatch(level, pos, (mesh, patch) -> {
			if (patch.cell() != pos.asLong())
				DomeWater.emit(emitter, level, pos, BlockPos.of(patch.cell()), mesh, List.of(patch));
			forEachPiece(level, mesh, patch, piece -> {
				if (patch.cell() != pos.asLong() || pos.equals(DomeWater.drawerOf(level, pos, mesh.dome, piece)))
					emit(emitter, mesh, patch, piece, pos);
			});
		});
		if ((pos.getX() + 2 & 15) > 3 && (pos.getZ() + 2 & 15) > 3)
			return;
		// Las piezas junto al agua de las posiciones de la seccion de al lado que caen en esta.
		for (BlockPos near : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 2, 2))) {
			if (near.getX() >> 4 == pos.getX() >> 4 && near.getZ() >> 4 == pos.getZ() >> 4 || !level.getBlockState(near).is(DomeContent.FIELD))
				continue;
			BlockPos cell = near.immutable();
			DomeRenderer.forEachCell(cell, (mesh, patches) -> {
				if (DomeRenderer.isApart(mesh, cell.asLong()) || !DomeWater.isByCalm(level, cell, mesh.dome))
					return;
				for (DomeMesh.Patch patch : patches)
					forEachPiece(level, mesh, patch, piece -> {
						if (pos.equals(DomeWater.drawerOf(level, cell, mesh.dome, piece)))
							emit(emitter, mesh, patch, piece, pos);
					});
			});
		}
	}

	/** Un trozo entero, o partido por la superficie del agua y por los bloques si esta junto a ella. */
	private static void forEachPiece(BlockAndTintGetter level, DomeMesh mesh, DomeMesh.Patch patch, Consumer<List<DomeMesh.Vertex>> action) {
		BlockPos cell = BlockPos.of(patch.cell());
		float top = DomeWater.splitTop(level, cell, mesh.dome) - mesh.dome.center().getY() - 0.5f;
		if (DomeCrossings.crosses(patch.shape(), top)) {
			DomeWater.columns(level, cell, mesh.dome, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, -1, 0, -top))).forEach(action);
			DomeWater.columns(level, cell, mesh.dome, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, top))).forEach(action);
		} else {
			DomeWater.columns(level, cell, mesh.dome, patch.shape()).forEach(action);
		}
	}

	private void emit(QuadEmitter emitter, DomeMesh mesh, DomeMesh.Patch patch, List<DomeMesh.Vertex> shape, BlockPos pos) {
		if (shape.size() < 3)
			return;
		if (!DomeRenderer.isOutwardApart(mesh, patch.cell()))
			emit(emitter, mesh, patch, shape, pos, false);
		emit(emitter, mesh, patch, shape, pos, true);
	}

	private void emit(QuadEmitter emitter, DomeMesh mesh, DomeMesh.Patch patch, List<DomeMesh.Vertex> shape, BlockPos pos, boolean inside) {
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		BlockPos center = mesh.dome.center();
		float x = center.getX() - pos.getX() + 0.5f, y = center.getY() - pos.getY() + 0.5f, z = center.getZ() - pos.getZ() + 0.5f;
		Direction face = Direction.getNearest(patch.middle().x, patch.middle().y, patch.middle().z);
		int color = DomeRenderer.SHADE << 16 | DomeRenderer.SHADE << 8 | DomeRenderer.SHADE | Math.round(255 * LightLook.alpha()) << 24;
		DomeRenderer.quads(shape, inside, (a, b, c, d) -> {
			DomeMesh.Vertex[] corners = {a, b, c, d};
			for (int i = 0; i < 4; i++) {
				DomeMesh.Vertex p = corners[i];
				emitter.pos(i, p.x() + x, p.y() + y, p.z() + z).uv(i, sprite.getU(p.u()), sprite.getV(p.v())).color(i, color).lightmap(i, LightSheets.FULL_BRIGHT);
			}
			emitter.nominalFace(inside ? face.getOpposite() : face).emissive(true).emit();
		});
	}
}
