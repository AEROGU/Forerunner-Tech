package net.mcreator.fbab.client;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeEmitterBlock;
import net.mcreator.fbab.dome.DomeEmitterBlockEntity;
import net.mcreator.fbab.dome.DomeEmitterMenu;
import net.mcreator.fbab.dome.SetDomeRadiusPayload;

/**
 * Interfaz del emisor de domo: elige el radio, que se envia al aceptar, y guarda el polvo de blaze con el
 * que se evapora el agua de dentro. Con Escape no cambia el radio.
 */
public final class DomeEmitterScreen extends AbstractContainerScreen<DomeEmitterMenu> {
	private static final String KEY = "gui.forerunner_bridges_and_barriers.dome_emitter.";
	/** El fondo sale del de la tolva, para que siga a los paquetes de recursos: sus bordes, y su inventario abajo. */
	private static final ResourceLocation BACKGROUND = ResourceLocation.withDefaultNamespace("textures/gui/container/hopper.png"), SLOT = ResourceLocation.withDefaultNamespace("container/slot");
	private static final int WIDTH = 176, HEIGHT = 198, TOP = 6, STRIP_Y = 6, STRIP = 10, BOTTOM_Y = 50, BOTTOM = 83;
	private static final int TEXT = 0xFF404040;

	private int original, radius;
	private RadiusSlider slider;
	private Button evaporate;
	@Nullable
	private String hint;

	public DomeEmitterScreen(DomeEmitterMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
		imageWidth = WIDTH;
		imageHeight = HEIGHT;
		original = radius = inventory.player.level().getBlockEntity(menu.pos) instanceof DomeEmitterBlockEntity emitter ? emitter.radius() : Dome.DEFAULT_RADIUS;
		inventoryLabelY = DomeEmitterMenu.INVENTORY_Y - 11;
	}

	@Override
	protected void init() {
		super.init();
		int left = leftPos + 8, inner = WIDTH - 16;
		addRenderableWidget(Button.builder(Component.literal("-"), button -> slider.set(radius - 1)).bounds(left, topPos + 18, 20, 20).build());
		slider = addRenderableWidget(new RadiusSlider(left + 22, topPos + 18, inner - 44));
		addRenderableWidget(Button.builder(Component.literal("+"), button -> slider.set(radius + 1)).bounds(left + inner - 20, topPos + 18, 20, 20).build());
		evaporate = addRenderableWidget(Button.builder(Component.translatable(KEY + "evaporate"), button -> minecraft.gameMode.handleInventoryButtonClick(menu.containerId, DomeEmitterMenu.EVAPORATE)).bounds(left + 22, topPos + 57, inner - 22, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> accept()).bounds(left, topPos + 81, inner / 2 - 1, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).bounds(left + inner / 2 + 1, topPos + 81, inner / 2 - 1, 20).build());
		hint = null;
		refresh();
	}

	@Override
	protected void containerTick() {
		super.containerTick();
		refresh();
	}

	/** El boton solo se puede pulsar con el domo encendido y el polvo puesto; si no, dice que falta. */
	private void refresh() {
		BlockState state = minecraft.level.getBlockState(menu.pos);
		boolean lit = state.is(DomeContent.EMITTER) && state.getValue(DomeEmitterBlock.POWERED);
		String now = menu.isBusy() ? "evaporate.busy" : !lit ? "evaporate.off" : !menu.hasFuel() ? "evaporate.fuel" : "evaporate.about";
		evaporate.active = now.equals("evaporate.about");
		if (!now.equals(hint)) {
			hint = now;
			evaporate.setTooltip(Tooltip.create(Component.translatable(KEY + now, DomeEmitterMenu.FUEL)));
		}
	}

	private void accept() {
		if (radius != original)
			PacketDistributor.sendToServer(new SetDomeRadiusPayload(menu.pos, radius));
		onClose();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
		super.render(graphics, mouseX, mouseY, partial);
		renderTooltip(graphics, mouseX, mouseY);
	}

	@Override
	protected void renderBg(GuiGraphics graphics, float partial, int mouseX, int mouseY) {
		strip(graphics, topPos, 0, TOP);
		int end = topPos + HEIGHT - BOTTOM;
		for (int y = topPos + TOP; y < end; y += STRIP)
			strip(graphics, y, STRIP_Y, Math.min(STRIP, end - y));
		strip(graphics, end, BOTTOM_Y, BOTTOM);
		graphics.blitSprite(SLOT, leftPos + DomeEmitterMenu.FUEL_X - 1, topPos + DomeEmitterMenu.FUEL_Y - 1, 18, 18);
	}

	private void strip(GuiGraphics graphics, int y, int from, int height) {
		graphics.blit(BACKGROUND, leftPos, y, 0, from, WIDTH, height, 256, 256);
	}

	@Override
	protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
		super.renderLabels(graphics, mouseX, mouseY);
		Component size = Component.translatable(KEY + "size", radius * 2 + 1);
		graphics.drawString(font, size, (WIDTH - font.width(size)) / 2, 43, TEXT, false);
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
			setMessage(Component.translatable(KEY + "radius", radius));
		}

		@Override
		protected void applyValue() {
			radius = Dome.MIN_RADIUS + (int) Math.round(value * (Dome.MAX_RADIUS - Dome.MIN_RADIUS));
		}
	}
}
