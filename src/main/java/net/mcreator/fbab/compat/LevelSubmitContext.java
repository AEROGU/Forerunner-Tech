package net.mcreator.fbab.compat;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;

/** Lo que hace falta para dibujar en el mundo, con la forma del de Fabric. */
public record LevelSubmitContext(LevelRenderState levelState, PoseStack poseStack, SubmitNodeCollector submitNodeCollector) {
}
