package net.mcreator.fbab.event;

import net.minecraft.commands.ParseBox;
import net.minecraft.commands.CommandSourceStack;

import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.Event;

public class MiscEvents {
	public static final Event<CommandExecute> COMMAND_EXECUTE = EventFactory.createArrayBacked(CommandExecute.class, (callbacks) -> (source, results) -> {
		for (CommandExecute event : callbacks) {
			boolean result = event.onCommandExecuted(source, results);
			if (!result) {
				return false;
			}
		}
		return true;
	});

	@FunctionalInterface
	public interface CommandExecute {
		boolean onCommandExecuted(CommandSourceStack source, ParseBox.Result results);
	}
}
