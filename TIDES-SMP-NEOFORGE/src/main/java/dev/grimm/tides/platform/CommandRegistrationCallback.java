package dev.grimm.tides.platform;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/** Commands are added here; fed by NeoForge's RegisterCommandsEvent. */
public final class CommandRegistrationCallback {

	@FunctionalInterface
	public interface Listener {
		void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext context, Commands.CommandSelection selection);
	}

	public static final Event<Listener> EVENT = EventFactory.createArrayBacked(Listener.class,
			listeners -> (dispatcher, context, selection) -> {
				for (Listener listener : listeners) {
					listener.register(dispatcher, context, selection);
				}
			});

	private CommandRegistrationCallback() {}
}
