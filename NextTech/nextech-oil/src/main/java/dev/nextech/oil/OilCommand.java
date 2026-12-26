package dev.nextech.oil;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;

/** {@code /nextech_oil nearest}: tells operators where the nearest field and the nearest seep are. */
final class OilCommand {
	private static final int SEARCH = 4 * OilMap.REGION;

	private OilCommand() {
	}

	static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("nextech_oil").requires(source -> source.hasPermission(2))
				.then(Commands.literal("nearest").executes(OilCommand::nearest)));
	}

	private static int nearest(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		BlockPos here = BlockPos.containing(source.getPosition());
		OilFields oil = OilFields.of(source.getLevel());
		Optional<OilField> field = oil.within(here, SEARCH).stream().min(Comparator.comparingDouble(f -> far(here, f.x(), f.z())));
		if (field.isEmpty()) {
			source.sendFailure(Component.literal("There is no oil in this dimension"));
			return 0;
		}
		OilField f = field.get();
		source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Oil field, radius %d, %,d buckets, still at %d %%, middle at ", f.radius(), f.capacity() / 81_000,
				(int) Math.ceil(100 * oil.left(f)))).append(place(f.x(), f.z())), false);
		oil.within(here, SEARCH).stream().flatMap(o -> o.seeps().stream()).min(Comparator.comparingDouble(s -> far(here, s.x(), s.z())))
				.ifPresent(s -> source.sendSuccess(() -> Component.literal("Seep, if the chunk was made with this mod: ").append(place(s.x(), s.z())), false));
		return 1;
	}

	private static double far(BlockPos here, int x, int z) {
		return Math.hypot(x - here.getX(), z - here.getZ());
	}

	private static Component place(int x, int z) {
		return Component.literal("[" + x + " " + z + "]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withClickEvent(new ClickEvent.SuggestCommand("/tp @s " + x + " ~ " + z)));
	}
}
