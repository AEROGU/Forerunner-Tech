package net.mcreator.fbab.client;

import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.minecraft.commands.Commands;
import net.mcreator.fbab.compat.Net;
import java.util.EnumMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.mcreator.fbab.compat.ClientEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import net.mcreator.fbab.config.ForerunnerConfig;
import net.mcreator.fbab.shield.ConfigPayload;

/**
 * Pantalla de configuracion. Se abre desde la lista de mods o con /forerunner_config.
 *
 * Dentro de una partida muestra y cambia la configuracion del servidor, que es la que vale; fuera,
 * la del archivo de este equipo. Lo que es cosa de cada jugador se guarda siempre en su equipo.
 * Con Escape no cambia nada.
 */
public final class ConfigScreen extends Screen {
	private static final String KEY = "gui.forerunner_bridges_and_barriers.config.";
	private static final int WIDTH = 300, BOX = 60;

	@Nullable
	private final Screen parent;
	private final Map<ForerunnerConfig.Value, EditBox> boxes = new EnumMap<>(ForerunnerConfig.Value.class);
	/** Lo escrito, para que no se pierda al cambiar el tamano de la ventana. */
	private final Map<ForerunnerConfig.Value, String> texts = new EnumMap<>(ForerunnerConfig.Value.class);
	private final Map<ForerunnerConfig.Value, Integer> original = new EnumMap<>(ForerunnerConfig.Value.class);
	private final boolean remote;
	private boolean editable;
	private Button done;

	public ConfigScreen(@Nullable Screen parent) {
		super(Component.translatable(KEY + "title"));
		this.parent = parent;
		remote = Minecraft.getInstance().level != null && ClientEvents.canSend(ConfigPayload.TYPE);
		editable = !remote;
		Map<ForerunnerConfig.Value, Integer> values = new EnumMap<>(ForerunnerConfig.Value.class);
		for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values())
			values.put(value, ForerunnerConfig.get(value));
		fill(values);
		if (remote)
			ClientEvents.sendToServer(new ConfigPayload(Map.of(), false));
	}

	public static void register() {
		Net.onClient(ConfigPayload.TYPE, payload -> {
			if (Minecraft.getInstance().screen instanceof ConfigScreen screen)
				screen.receive(payload);
		});
		// Al enviar un comando se cierra el chat, asi que la pantalla se abre despues.
		NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) -> event.getDispatcher().register(Commands.literal("forerunner_config").executes(context -> {
			Minecraft minecraft = Minecraft.getInstance();
			minecraft.tell(() -> minecraft.setScreen(new ConfigScreen(null)));
			return 1;
		})));
	}

	private void receive(ConfigPayload payload) {
		editable = payload.editable();
		fill(payload.values());
		rebuildWidgets();
	}

	private void fill(Map<ForerunnerConfig.Value, Integer> values) {
		original.putAll(values);
		values.forEach((value, number) -> texts.put(value, number.toString()));
	}

	@Override
	protected void init() {
		boxes.clear();
		int left = (width - WIDTH) / 2, top = top(), row = row();
		for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values()) {
			EditBox box = new EditBox(font, left + WIDTH - BOX, top, BOX, row - 2, name(value));
			box.setMaxLength(6);
			box.setValue(texts.get(value));
			box.setEditable(canEdit(value));
			box.setTooltip(Tooltip.create(Component.translatable(KEY + value.key() + ".about").append("\n").append(Component.translatable(KEY + "range", value.min, value.max, value.byDefault))));
			box.setResponder(text -> {
				texts.put(value, text);
				check();
			});
			boxes.put(value, addRenderableWidget(box));
			top += row;
		}
		int third = (WIDTH - 8) / 3;
		top += 6;
		done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> accept()).bounds(left, top, third, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(KEY + "reset"), button -> {
			for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values()) {
				if (canEdit(value))
					boxes.get(value).setValue(Integer.toString(value.byDefault));
			}
		}).bounds(left + third + 4, top, third, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).bounds(left + 2 * third + 8, top, third, 20).build());
		check();
	}

	private int top() {
		return Math.max(24, (height - row() * ForerunnerConfig.Value.values().length - 26) / 2);
	}

	/** Alto de cada fila: se aprieta si no caben con los botones. */
	private int row() {
		return Math.clamp((height - 54) / ForerunnerConfig.Value.values().length, 12, 18);
	}

	private boolean canEdit(ForerunnerConfig.Value value) {
		return editable || value.isPersonal();
	}

	private static Component name(ForerunnerConfig.Value value) {
		return Component.translatable(KEY + value.key());
	}

	/** El numero escrito, o null si no vale. */
	@Nullable
	private Integer number(ForerunnerConfig.Value value) {
		try {
			int number = Integer.parseInt(texts.get(value).trim());
			return value.clamp(number) == number ? number : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void check() {
		boolean valid = true;
		for (Map.Entry<ForerunnerConfig.Value, EditBox> entry : boxes.entrySet()) {
			boolean good = number(entry.getKey()) != null;
			entry.getValue().setTextColor(good ? 0xFFE0E0E0 : 0xFFFF5555);
			valid &= good || !canEdit(entry.getKey());
		}
		if (done != null)
			done.active = valid;
	}

	private void accept() {
		Map<ForerunnerConfig.Value, Integer> local = new EnumMap<>(ForerunnerConfig.Value.class), shared = new EnumMap<>(ForerunnerConfig.Value.class);
		for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values()) {
			Integer number = number(value);
			if (canEdit(value) && number != null && !number.equals(original.get(value)))
				(remote && !value.isPersonal() ? shared : local).put(value, number);
		}
		if (!shared.isEmpty())
			ClientEvents.sendToServer(new ConfigPayload(shared, true));
		if (!local.isEmpty()) {
			ForerunnerConfig.set(local);
			LightLook.update();
		}
		onClose();
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
		super.render(graphics, mouseX, mouseY, partial);
		int left = (width - WIDTH) / 2, top = top(), row = row();
		graphics.drawCenteredString(font, title, width / 2, top - 18, 0xFFFFFFFF);
		for (ForerunnerConfig.Value value : ForerunnerConfig.Value.values()) {
			graphics.drawString(font, name(value), left, top + (row - 10) / 2, 0xFFE0E0E0);
			top += row;
		}
		if (!editable)
			graphics.drawCenteredString(font, Component.translatable(KEY + "locked"), width / 2, top + 30, 0xFFFFAA55);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
