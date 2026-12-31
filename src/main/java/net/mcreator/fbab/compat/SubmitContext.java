package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;

/**
 * Lo que se va a dibujar en un fotograma. Hace el papel del LevelSubmitContext de Fabric en las versiones
 * nuevas: todo se apunta antes del agua, y se dibuja en dos tandas, antes y despues de lo translucido del mundo.
 */
public final class SubmitContext {
	@FunctionalInterface
	public interface Geometry {
		void render(PoseStack.Pose pose, VertexConsumer buffer);
	}

	private record Submit(int order, PoseStack.Pose pose, RenderType type, Geometry geometry) {
	}

	private static final MultiBufferSource.BufferSource BUFFERS = MultiBufferSource.immediate(new ByteBufferBuilder(1 << 20));

	private final PoseStack pose = new PoseStack();
	private final List<Submit> before = new ArrayList<>(), after = new ArrayList<>();
	private final Vec3 camera;
	private final float partial, fogStart, fogEnd;

	public SubmitContext(Vec3 camera, float partial) {
		this.camera = camera;
		this.partial = partial;
		// La niebla del final de lo cargado, con las mismas cuentas que el juego.
		float distance = Math.max(Minecraft.getInstance().gameRenderer.getRenderDistance(), 32);
		fogEnd = distance;
		fogStart = distance - Math.clamp(distance / 10, 4, 64);
	}

	public PoseStack poseStack() {
		return pose;
	}

	public Vec3 camera() {
		return camera;
	}

	public float partial() {
		return partial;
	}

	public float fogStart() {
		return fogStart;
	}

	public float fogEnd() {
		return fogEnd;
	}

	/** @param afterTranslucent si va despues del agua y de los demas bloques translucidos */
	public void submit(int order, boolean afterTranslucent, PoseStack pose, RenderType type, Geometry geometry) {
		(afterTranslucent ? after : before).add(new Submit(order, pose.last().copy(), type, geometry));
	}

	public void drawBefore() {
		draw(before);
	}

	public void drawAfter() {
		if (after.isEmpty())
			return;
		// Con los graficos fabulosos lo translucido va en su propia imagen.
		RenderTarget translucent = Minecraft.getInstance().levelRenderer.getTranslucentTarget();
		if (translucent != null)
			translucent.bindWrite(false);
		draw(after);
		if (translucent != null)
			Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
	}

	private static void draw(List<Submit> submits) {
		submits.sort(Comparator.comparingInt(Submit::order));
		for (Submit submit : submits) {
			submit.geometry.render(submit.pose, BUFFERS.getBuffer(submit.type));
			BUFFERS.endBatch(submit.type);
		}
		submits.clear();
	}
}
