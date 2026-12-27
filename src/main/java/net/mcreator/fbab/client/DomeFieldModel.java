package net.mcreator.fbab.client;

import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Cada bloque de campo dibuja en la malla del chunk los trozos de cupula que le tocan. */
final class DomeFieldModel implements BlockStateModel {
	private final BlockStateModel model;

	DomeFieldModel(BlockStateModel model) {
		this.model = model;
	}

	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<@Nullable Direction> cullTest) {
		DomeRenderer.forEachPatch(level, pos, (mesh, patch) -> {
			emit(emitter, mesh, patch, pos, false);
			emit(emitter, mesh, patch, pos, true);
		});
	}

	private void emit(QuadEmitter emitter, DomeMesh mesh, DomeMesh.Patch patch, BlockPos pos, boolean inside) {
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		BlockPos center = mesh.dome.center();
		float x = center.getX() - pos.getX() + 0.5f, y = center.getY() - pos.getY() + 0.5f, z = center.getZ() - pos.getZ() + 0.5f;
		Direction face = Direction.getApproximateNearest(patch.middle().x, patch.middle().y, patch.middle().z);
		int color = DomeRenderer.SHADE << 16 | DomeRenderer.SHADE << 8 | DomeRenderer.SHADE | Math.round(255 * LightLook.alpha()) << 24;
		DomeRenderer.quads(patch.shape(), inside, (a, b, c, d) -> {
			DomeMesh.Vertex[] corners = {a, b, c, d};
			for (int i = 0; i < 4; i++) {
				DomeMesh.Vertex p = corners[i];
				emitter.pos(i, p.x() + x, p.y() + y, p.z() + z).uv(i, sprite.getU(p.u()), sprite.getV(p.v())).color(i, color).lightmap(i, LightSheets.FULL_BRIGHT);
			}
			emitter.nominalFace(inside ? face.getOpposite() : face).cullFace(null).chunkLayer(ChunkSectionLayer.TRANSLUCENT).emissive(true).ambientOcclusion(TriState.FALSE).shadeDirectionOverride(Direction.UP).emit();
		});
	}

	@Override
	public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
	}

	@Override
	public Material.Baked particleMaterial() {
		return model.particleMaterial();
	}

	@Override
	public int materialFlags() {
		return BakedQuad.FLAG_TRANSLUCENT | BakedQuad.FLAG_ANIMATED;
	}
}
