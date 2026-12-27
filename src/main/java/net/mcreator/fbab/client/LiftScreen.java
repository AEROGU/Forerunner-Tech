package net.mcreator.fbab.client;

import java.util.function.IntConsumer;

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

import net.mcreator.fbab.lift.LiftBlockEntity;
import net.mcreator.fbab.lift.SetLiftPayload;

/** Interfaz del elevador: elige la altura, salvo en los de techo, y a cuantos bloques te deja. Con Escape no cambia nada. */
@Environment(EnvType.CLIENT)
final class LiftScreen extends Screen {
	private static final String KEY = "gui.forerunner_bridges_and_barriers.gravity_lift.";
	private static final int WIDTH = 220;

	private final BlockPos pos;
	private final boolean hanging;
	private final int originalHeight, originalForward;
	private int liftHeight, forward;

	LiftScreen(LiftBlockEntity lift) {
		super(Component.translatable(KEY + "title"));
		pos = lift.getBlockPos();
		hanging = lift.isHanging();
		originalHeight = liftHeight = lift.height();
		originalForward = forward = lift.forward();
	}

	@Override
	protected void init() {
		int left = (width - WIDTH) / 2, top = height / 2 - 32;
		if (!hanging)
			row(left, top, "height", liftHeight, LiftBlockEntity.MIN_HEIGHT, LiftBlockEntity.MAX_HEIGHT, value -> liftHeight = value);
		row(left, top + (hanging ? 13 : 26), "forward", forward, LiftBlockEntity.MIN_FORWARD, LiftBlockEntity.MAX_FORWARD, value -> forward = value);
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> accept()).bounds(left, top + 84, WIDTH / 2 - 2, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).bounds(left + WIDTH / 2 + 2, top + 84, WIDTH / 2 - 2, 20).build());
	}

	private void row(int left, int top, String name, int value, int min, int max, IntConsumer changed) {
		ValueSlider slider = new ValueSlider(left + 24, top, WIDTH - 48, KEY + name, value, min, max, changed);
		addRenderableWidget(Button.builder(Component.literal("-"), button -> slider.set(slider.current - 1)).bounds(left, top, 20, 20).build());
		addRenderableWidget(slider);
		addRenderableWidget(Button.builder(Component.literal("+"), button -> slider.set(slider.current + 1)).bounds(left + WIDTH - 20, top, 20, 20).build());
	}

	private void accept() {
		if (liftHeight != originalHeight || forward != originalForward)
			ClientPlayNetworking.send(new SetLiftPayload(pos, liftHeight, forward));
		onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(font, title, width / 2, height / 2 - 54, 0xFFFFFFFF);
		graphics.centeredText(font, Component.translatable(KEY + "hint"), width / 2, height / 2 + 22, 0xFFC8B4FF);
		graphics.centeredText(font, Component.translatable(KEY + "leave"), width / 2, height / 2 + 34, 0xFFC8B4FF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private static final class ValueSlider extends AbstractSliderButton {
		private final String key;
		private final int min, max;
		private final IntConsumer changed;
		private int current;

		ValueSlider(int x, int y, int width, String key, int current, int min, int max, IntConsumer changed) {
			super(x, y, width, 20, Component.empty(), (current - min) / (double) (max - min));
			this.key = key;
			this.min = min;
			this.max = max;
			this.changed = changed;
			this.current = current;
			updateMessage();
		}

		void set(int newValue) {
			current = Math.clamp(newValue, min, max);
			value = (current - min) / (double) (max - min);
			changed.accept(current);
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable(key, current));
		}

		@Override
		protected void applyValue() {
			current = min + (int) Math.round(value * (max - min));
			changed.accept(current);
		}
	}
}
