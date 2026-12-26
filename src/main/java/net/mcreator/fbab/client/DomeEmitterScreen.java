package net.mcreator.fbab.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeEmitterBlockEntity;
import net.mcreator.fbab.dome.SetDomeRadiusPayload;

/** Interfaz del emisor de domo: elige el radio y lo envia al aceptar. Con Escape no cambia nada. */
@Environment(EnvType.CLIENT)
final class DomeEmitterScreen extends Screen {
	private static final int WIDTH = 200;

	private final BlockPos pos;
	private final int original;
	private int radius;
	private RadiusSlider slider;

	DomeEmitterScreen(DomeEmitterBlockEntity emitter) {
		super(Component.translatable("gui.forerunner_bridges_and_barriers.dome_emitter.title"));
		pos = emitter.getBlockPos();
		original = radius = emitter.radius();
	}

	@Override
	protected void init() {
		int left = (width - WIDTH) / 2, top = height / 2 - 20;
		addRenderableWidget(Button.builder(Component.literal("-"), button -> slider.set(radius - 1)).bounds(left, top, 20, 20).build());
		slider = addRenderableWidget(new RadiusSlider(left + 24, top, WIDTH - 48));
		addRenderableWidget(Button.builder(Component.literal("+"), button -> slider.set(radius + 1)).bounds(left + WIDTH - 20, top, 20, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> accept()).bounds(left, top + 46, WIDTH / 2 - 2, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).bounds(left + WIDTH / 2 + 2, top + 46, WIDTH / 2 - 2, 20).build());
	}

	private void accept() {
		if (radius != original)
			ClientPlayNetworking.send(new SetDomeRadiusPayload(pos, radius));
		onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(font, title, width / 2, height / 2 - 42, 0xFFFFFFFF);
		graphics.centeredText(font, Component.translatable("gui.forerunner_bridges_and_barriers.dome_emitter.size", radius * 2 + 1), width / 2, height / 2 + 8, 0xFFA0E8F0);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private final class RadiusSlider extends AbstractSliderButton {
		RadiusSlider(int x, int y, int width) {
			super(x, y, width, 20, Component.empty(), fraction(radius));
			updateMessage();
		}

		private static double fraction(int radius) {
			return (radius - Dome.MIN_RADIUS) / (double) (Dome.MAX_RADIUS - Dome.MIN_RADIUS);
		}

		void set(int value) {
			radius = Dome.clampRadius(value);
			this.value = fraction(radius);
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable("gui.forerunner_bridges_and_barriers.dome_emitter.radius", radius));
		}

		@Override
		protected void applyValue() {
			radius = Dome.MIN_RADIUS + (int) Math.round(value * (Dome.MAX_RADIUS - Dome.MIN_RADIUS));
		}
	}
}
