package net.mcreator.fbab.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.building.ForerunnerPanelBlock;
import net.mcreator.fbab.building.ForerunnerPanelBlockEntity;
import net.mcreator.fbab.building.SetPanelPayload;

/** Menu del panel: elige si funciona como palanca o como boton y, como boton, su estado base y cuanto tarda en volver a el. Con Escape no cambia nada. */
@Environment(EnvType.CLIENT)
public final class PanelScreen extends Screen {
	private static final String KEY = "gui.forerunner_bridges_and_barriers.forerunner_panel.";
	private static final int WIDTH = 220, ROW = 26;

	private final BlockPos pos;
	private final boolean originalTimed, originalRestsOn;
	private final int originalSeconds;
	private boolean timed, restsOn;
	private int seconds;

	private PanelScreen(BlockPos pos, boolean timed, boolean restsOn, int seconds) {
		super(Component.translatable(KEY + "title"));
		this.pos = pos;
		this.timed = originalTimed = timed;
		this.restsOn = originalRestsOn = restsOn;
		this.seconds = originalSeconds = seconds;
	}

	public static void register() {
		ForerunnerPanelBlock.screenOpener = pos -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level == null)
				return;
			BlockState state = minecraft.level.getBlockState(pos);
			if (state.getBlock() instanceof ForerunnerPanelBlock)
				minecraft.gui.setScreen(new PanelScreen(pos, state.getValue(ForerunnerPanelBlock.TIMED), ForerunnerPanelBlock.restsOn(state), minecraft.level.getBlockEntity(pos) instanceof ForerunnerPanelBlockEntity panel ? panel.seconds() : ForerunnerPanelBlockEntity.DEFAULT_SECONDS));
		};
	}

	@Override
	protected void init() {
		int left = (width - WIDTH) / 2, top = top();
		addRenderableWidget(Button.builder(Component.translatable(KEY + (timed ? "button" : "lever")), button -> {
			timed = !timed;
			rebuildWidgets();
		}).bounds(left, top, WIDTH, 20).build());
		top += ROW;
		Button base = Button.builder(Component.translatable(KEY + (restsOn ? "rests_on" : "rests_off")), button -> {
			restsOn = !restsOn;
			rebuildWidgets();
		}).bounds(left, top, WIDTH, 20).build();
		base.active = timed;
		addRenderableWidget(base);
		top += ROW;
		LiftScreen.ValueSlider slider = new LiftScreen.ValueSlider(left + 24, top, WIDTH - 48, KEY + (restsOn ? "seconds_off" : "seconds"), seconds, ForerunnerPanelBlockEntity.MIN_SECONDS, ForerunnerPanelBlockEntity.MAX_SECONDS, value -> seconds = value);
		Button less = Button.builder(Component.literal("-"), button -> slider.step(-1)).bounds(left, top, 20, 20).build(), more = Button.builder(Component.literal("+"), button -> slider.step(1)).bounds(left + WIDTH - 20, top, 20, 20).build();
		less.active = slider.active = more.active = timed;
		addRenderableWidget(less);
		addRenderableWidget(slider);
		addRenderableWidget(more);
		top += ROW + 20;
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> accept()).bounds(left, top, WIDTH / 2 - 2, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).bounds(left + WIDTH / 2 + 2, top, WIDTH / 2 - 2, 20).build());
	}

	private int top() {
		return height / 2 - 45;
	}

	private void accept() {
		if (timed != originalTimed || restsOn != originalRestsOn || seconds != originalSeconds)
			ClientPlayNetworking.send(new SetPanelPayload(pos, timed, restsOn, seconds));
		onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(font, title, width / 2, top() - 22, 0xFFFFFFFF);
		graphics.centeredText(font, Component.translatable(KEY + (!timed ? "lever.about" : restsOn ? "button.about_on" : "button.about")), width / 2, top() + 3 * ROW + 4, timed ? 0xFFFFC46E : 0xFF8CE6FF);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
