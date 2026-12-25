package dev.grimm.tides.vfx;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * How gameplay code shows a visual effect. The server only names the effect; its appearance is
 * entirely in the clients' assets. Effects never change gameplay.
 */
public final class Vfx {

	private static final double RANGE = 96;

	private static int nextInstance;

	private Vfx() {}

	public static void init() {
		PayloadTypeRegistry.clientboundPlay().register(VfxPayloads.Play.TYPE, VfxPayloads.Play.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(VfxPayloads.Stop.TYPE, VfxPayloads.Stop.CODEC);
	}

	/**
	 * Show an effect from one entity to another (which may be the same) to everyone who can see
	 * either. Server side only.
	 *
	 * @return an ID for {@link #stop}
	 */
	public static int play(Identifier effect, Entity source, Entity target) {
		ServerLevel level = (ServerLevel) source.level();
		int instance = ++nextInstance;
		var payload = new VfxPayloads.Play(instance, effect, source.getId(), centre(source), target.getId(),
				centre(target));
		for (ServerPlayer player : viewers(source, target)) {
			if (player.level() == level) {
				send(player, payload);
			}
		}
		return instance;
	}

	/** Show an effect between two fixed points, to everyone near the first. */
	public static void playAt(Identifier effect, ServerLevel level, Vec3 source, Vec3 target) {
		var payload = new VfxPayloads.Play(++nextInstance, effect, -1, source, -1, target);
		PlayerLookup.around(level, source, RANGE).forEach(player -> send(player, payload));
	}

	/** End an effect early, for everyone in the level. */
	public static void stop(ServerLevel level, int instance) {
		PlayerLookup.level(level).forEach(player -> send(player, new VfxPayloads.Stop(instance)));
	}

	/** Everyone who should see an effect between these two. */
	public static Set<ServerPlayer> viewers(Entity source, Entity target) {
		Set<ServerPlayer> viewers = new LinkedHashSet<>();
		for (Entity entity : new Entity[] {source, target}) {
			viewers.addAll(PlayerLookup.tracking(entity));
			// An entity is not listed as tracking itself.
			if (entity instanceof ServerPlayer player) {
				viewers.add(player);
			}
		}
		return viewers;
	}

	private static Vec3 centre(Entity entity) {
		return entity.position().add(0, entity.getBbHeight() / 2, 0);
	}

	private static void send(ServerPlayer player, CustomPacketPayload payload) {
		if (ServerPlayNetworking.canSend(player, payload.type())) {
			ServerPlayNetworking.send(player, payload);
		}
	}

	/** {@code /tidesfx play <effect> <target>} previews an effect. Operators only; it does no harm. */
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("tidesfx")
				.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
				.then(Commands.literal("play")
						.then(Commands.argument("effect", IdentifierArgument.id())
								.then(Commands.argument("target", EntityArgument.entity()).executes(context -> {
									Entity source = context.getSource().getEntityOrException();
									Entity target = EntityArgument.getEntity(context, "target");
									if (target.level() != source.level()) {
										context.getSource().sendFailure(Component.literal("Target is in another dimension."));
										return 0;
									}
									play(IdentifierArgument.getId(context, "effect"), source, target);
									return 1;
								})))));
	}
}
