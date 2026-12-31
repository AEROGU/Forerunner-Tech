package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

import com.mojang.blaze3d.vertex.PoseStack;

/**
 * Reparte las caras de un modelo segun lo transparente que sea su textura, como hace el juego en las versiones
 * nuevas: aqui, si no, todo el modelo iria con la misma transparencia.
 */
public class LayeredModel extends BakedModelWrapper<BakedModel> {
	private static final Map<TextureAtlasSprite, RenderType> LAYERS = new ConcurrentHashMap<>();
	private static final ChunkRenderTypeSet ALL = ChunkRenderTypeSet.of(RenderType.solid(), RenderType.cutout(), RenderType.translucent());

	public LayeredModel(BakedModel model) {
		super(model);
	}

	/** Las texturas se han vuelto a cargar. */
	static void clear() {
		LAYERS.clear();
	}

	private static RenderType layerOf(TextureAtlasSprite sprite) {
		return LAYERS.computeIfAbsent(sprite, key -> {
			NativeImage image = key.contents().getOriginalImage();
			boolean holes = false;
			for (int y = 0; y < image.getHeight(); y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					int alpha = image.getPixelRGBA(x, y) >>> 24;
					if (alpha > 0 && alpha < 255)
						return RenderType.translucent();
					holes |= alpha == 0;
				}
			}
			return holes ? RenderType.cutout() : RenderType.solid();
		});
	}

	@Override
	public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
		return ALL;
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType layer) {
		List<BakedQuad> quads = originalModel.getQuads(state, side, random, data, null);
		if (layer == null || quads.isEmpty())
			return quads;
		int count = 0;
		for (BakedQuad quad : quads) {
			if (layerOf(quad.getSprite()) == layer)
				count++;
		}
		// Lo normal es que sean todas de la misma: entonces no se copia nada.
		if (count == 0)
			return List.of();
		if (count == quads.size())
			return quads;
		List<BakedQuad> mine = new ArrayList<>(count);
		for (BakedQuad quad : quads) {
			if (layerOf(quad.getSprite()) == layer)
				mine.add(quad);
		}
		return mine;
	}

	@Override
	public List<RenderType> getRenderTypes(ItemStack stack, boolean fabulous) {
		RandomSource random = RandomSource.create(42);
		for (int i = -1; i < 6; i++) {
			for (BakedQuad quad : originalModel.getQuads(null, i < 0 ? null : Direction.from3DDataValue(i), random, ModelData.EMPTY, null)) {
				if (layerOf(quad.getSprite()) == RenderType.translucent())
					return List.of(fabulous ? Sheets.translucentCullBlockSheet() : Sheets.translucentItemSheet());
			}
		}
		return List.of(Sheets.cutoutBlockSheet());
	}

	@Override
	public List<BakedModel> getRenderPasses(ItemStack stack, boolean fabulous) {
		return List.of(this);
	}

	@Override
	public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean leftHand) {
		super.applyTransform(context, pose, leftHand);
		return this;
	}
}
