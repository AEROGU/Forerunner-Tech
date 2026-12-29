package net.mcreator.fbab.client;

import java.util.function.IntConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import net.mcreator.fbab.lift.LiftBlockEntity;
import net.mcreator.fbab.lift.SetLiftPayload;

/**
 * Interfaz del elevador: elige la altura, salvo en los de techo, a cuantos bloques te deja y lo rapido que
 * sube, si no lo ha fijado el servidor. Con Escape no cambia nada.
 */
@Environment(EnvType.CLIENT)
final class LiftScreen extends Screen {
	private static final String KEY = "gui.forerunner_bridges_and_barriers.gravity_lift.";
	private static final int WIDTH = 220, ROW = 26;

	private final BlockPos pos;
	private final boolean hanging;
	private final boolean speedFixed;
	private final int originalHeight, originalForward, originalSpeed;
	private int liftHeight, forward, speed;

	LiftScreen(LiftBlockEntity lift) {
		super(Component.translatable(KEY + "title"));
		pos = lift.getBlockPos();
		hanging = lift.isHanging();
		originalHeight = liftHeight = lift.height();
		originalForward = forward = lift.forward();
		originalSpeed = speed = lift.speed();
		speedFixed = lift.isSpeedFixed();
	}

	@Override
	protected void init() {
		int left = (width - WIDTH) / 2, top = top();
		if (!hanging) {
			row(left, top, "height", liftHeight, LiftBlockEntity.MIN_HEIGHT, LiftBlockEntity.MAX_HEIGHT, value -> liftHeight = value);
			top += ROW;
		}
		row(left, top, "forward", forward, LiftBlockEntity.MIN_FORWARD, LiftBlockEntity.MAX_FORWARD, value -> forward = value);
		top += ROW;
		if (speedFixed) {
			Button fixed = Button.builder(Component.translatable(KEY + "speed_fixed", speed), button -> {
			}).bounds(left, top, WIDTH, 20).tooltip(Tooltip.create(Component.translatable(KEY + "speed_fixed.about"))).build();
			fixed.active = false;
			addRenderableWidget(fixed);
		} else {
			row(left, top, "speed", speed, LiftBlockEntity.MIN_SPEED, LiftBlockEntity.MAX_SPEED, value -> speed = value);
		}
		top += ROW + 32;
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> accept()).bounds(left, top, WIDTH / 2 - 2, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).bounds(left + WIDTH / 2 + 2, top, WIDTH / 2 - 2, 20).build());
	}

	private int top() {
		return height / 2 - (hanging ? 32 : 45);
	}

	private void row(int left, int top, String name, int value, int min, int max, IntConsumer changed) {
		ValueSlider slider = new ValueSlider(left + 24, top, WIDTH - 48, KEY + name, value, min, max, changed);
		addRenderableWidget(Button.builder(Component.literal("-"), button -> slider.step(-1)).bounds(left, top, 20, 20).build());
		addRenderableWidget(slider);
		addRenderableWidget(Button.builder(Component.literal("+"), button -> slider.step(1)).bounds(left + WIDTH - 20, top, 20, 20).build());
	}

	private void accept() {
		if (liftHeight != originalHeight || forward != originalForward || speed != originalSpeed)
			ClientPlayNetworking.send(new SetLiftPayload(pos, liftHeight, forward, speed));
		onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		int hints = top() + (hanging ? 2 : 3) * ROW + 4;
		graphics.centeredText(font, title, width / 2, top() - 22, 0xFFFFFFFF);
		graphics.centeredText(font, Component.translatable(KEY + "hint"), width / 2, hints, 0xFFC8B4FF);
		graphics.centeredText(font, Component.translatable(KEY + "leave"), width / 2, hints + 12, 0xFFC8B4FF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** Un valor entero entre dos limites. Lo usa tambien el menu del panel. */
	static final class ValueSlider extends AbstractSliderButton {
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

		void step(int by) {
			current = Math.clamp(current + by, min, max);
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
