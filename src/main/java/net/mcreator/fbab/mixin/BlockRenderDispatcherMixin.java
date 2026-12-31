package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeFieldBlock;

/** El agua que un domo retiene se dibuja con el bloque del campo: el brillo del campo no debe iluminarla. La cupula lleva el suyo en sus vertices. */
@Mixin(BlockRenderDispatcher.class)
public abstract class BlockRenderDispatcherMixin {
	@WrapMethod(method = "renderBatched(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;ZLnet/minecraft/util/RandomSource;Lnet/neoforged/neoforge/client/model/data/ModelData;Lnet/minecraft/client/renderer/RenderType;)V")
	private void fbab$unlit(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack pose, VertexConsumer buffer, boolean cull, RandomSource random, ModelData data, RenderType layer, Operation<Void> original) {
		if (state.is(DomeContent.FIELD)) {
			DomeFieldBlock.drawUnlit(() -> original.call(state, pos, level, pose, buffer, cull, random, data, layer));
		} else {
			original.call(state, pos, level, pose, buffer, cull, random, data, layer);
		}
	}
}
