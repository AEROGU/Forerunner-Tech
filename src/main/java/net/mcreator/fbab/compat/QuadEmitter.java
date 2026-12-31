package net.mcreator.fbab.compat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.util.TriState;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.quad.MutableQuad;

/**
 * Junta las caras de un bloque, con la forma del de Fabric, y las entrega como piezas de modelo de NeoForge.
 * Asi los modelos de este mod son los mismos en los dos.
 */
public final class QuadEmitter implements MutableQuadView {
	/** Caras con la misma sombra de esquinas: NeoForge la decide por pieza. */
	private record Part(List<List<BakedQuad>> quads, TriState ambientOcclusion, Material.Baked particleMaterial, int materialFlags) implements BlockStateModelPart {
		@Override
		public List<BakedQuad> getQuads(@Nullable Direction side) {
			return quads.get(index(side));
		}

		@Override
		public boolean useAmbientOcclusion() {
			return ambientOcclusion != TriState.FALSE;
		}

		private static int index(@Nullable Direction side) {
			return side == null ? 6 : side.ordinal();
		}
	}

	private static final int MAX_LIGHT = 15;

	private final MutableQuad quad = new MutableQuad();
	private final Deque<Predicate<MutableQuadView>> transforms = new ArrayDeque<>();
	private final Map<TriState, List<List<BakedQuad>>> quads = new EnumMap<>(TriState.class);
	private TriState shade = TriState.DEFAULT;
	@Nullable
	private Direction cullFace;
	private int flags;

	public QuadEmitter() {
		clear();
	}

	private void clear() {
		quad.reset();
		quad.setAmbientOcclusion(true);
		for (int i = 0; i < 4; i++)
			quad.setColor(i, -1);
		shade = TriState.DEFAULT;
		cullFace = null;
	}

	/** Cambio que se aplica a cada cara antes que los anteriores. Si da false, la cara no se dibuja. */
	public void pushTransform(Predicate<MutableQuadView> transform) {
		transforms.push(transform);
	}

	public void popTransform() {
		transforms.pop();
	}

	public QuadEmitter pos(int vertex, float x, float y, float z) {
		quad.setPosition(vertex, x, y, z);
		return this;
	}

	@Override
	public float posByIndex(int vertex, int axis) {
		return quad.positionComponent(vertex, axis);
	}

	@Override
	public float u(int vertex) {
		return quad.u(vertex);
	}

	@Override
	public float v(int vertex) {
		return quad.v(vertex);
	}

	@Override
	public QuadEmitter uv(int vertex, float u, float v) {
		quad.setUv(vertex, u, v);
		return this;
	}

	@Override
	public int color(int vertex) {
		return quad.color(vertex);
	}

	@Override
	public QuadEmitter color(int vertex, int color) {
		quad.setColor(vertex, color);
		return this;
	}

	@Override
	public int lightmap(int vertex) {
		return LightCoordsUtil.pack(quad.lightEmission(), quad.lightEmission());
	}

	public QuadEmitter emissive(boolean emissive) {
		quad.setLightEmission(emissive ? MAX_LIGHT : 0);
		return this;
	}

	@Override
	public boolean emissive() {
		return quad.lightEmission() == MAX_LIGHT;
	}

	@Override
	public TriState ambientOcclusion() {
		return shade;
	}

	@Override
	public QuadEmitter ambientOcclusion(TriState shade) {
		this.shade = shade;
		quad.setAmbientOcclusion(shade != TriState.FALSE);
		return this;
	}

	public QuadEmitter nominalFace(Direction face) {
		quad.setDirection(face);
		return this;
	}

	public QuadEmitter cullFace(@Nullable Direction face) {
		cullFace = face;
		return this;
	}

	/** NeoForge pide tambien con que se dibujaria en un objeto. Aqui da igual, pero no puede faltar. */
	public QuadEmitter sprite(TextureAtlasSprite sprite, ChunkSectionLayer layer) {
		if (layer.translucent()) {
			quad.setSprite(sprite, layer, Sheets.translucentBlockItemSheet(), Sheets.translucentBlockItemGlintSheet(), Sheets.translucentBlockItemGlintSpecialSheet());
		} else {
			quad.setSprite(sprite, layer, Sheets.cutoutBlockItemSheet(), Sheets.cutoutBlockItemGlintSheet(), Sheets.cutoutBlockItemGlintSpecialSheet());
		}
		return this;
	}

	public QuadEmitter shadeDirectionOverride(@Nullable Direction direction) {
		quad.setShadeOverride(direction);
		return this;
	}

	public QuadEmitter emit() {
		boolean drawn = true;
		for (Predicate<MutableQuadView> transform : transforms) {
			if (!transform.test(this)) {
				drawn = false;
				break;
			}
		}
		if (drawn) {
			BakedQuad baked = quad.toBakedQuad();
			flags |= baked.materialInfo().flags();
			quads.computeIfAbsent(shade, key -> {
				List<List<BakedQuad>> sides = new ArrayList<>();
				for (int i = 0; i < 7; i++)
					sides.add(new ArrayList<>());
				return sides;
			}).get(Part.index(cullFace)).add(baked);
		}
		clear();
		return this;
	}

	/** Las caras de otro modelo, con los cambios que haya puestos. */
	public void emitModel(BlockStateModel model, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		if (model instanceof EmittingModel emitting) {
			emitting.emitQuads(this, level, pos, state, random);
			return;
		}
		List<BlockStateModelPart> parts = new ArrayList<>();
		model.collectParts(level, pos, state, random, parts);
		for (BlockStateModelPart part : parts) {
			for (int i = 0; i < 7; i++) {
				Direction side = i == 6 ? null : Direction.values()[i];
				for (BakedQuad baked : part.getQuads(side)) {
					quad.setFrom(baked);
					shade = baked.materialInfo().ambientOcclusion() ? part.ambientOcclusion() : TriState.FALSE;
					cullFace = side;
					emit();
				}
			}
		}
	}

	void collect(Material.Baked particle, List<BlockStateModelPart> parts) {
		quads.forEach((shade, sides) -> parts.add(new Part(sides, shade, particle, flags)));
	}
}
