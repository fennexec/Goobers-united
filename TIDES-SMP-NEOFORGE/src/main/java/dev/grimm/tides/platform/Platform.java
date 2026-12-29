package dev.grimm.tides.platform;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Connects NeoForge to the small event, attachment, networking and registration layer the game
 * code is written against (this package). Call {@link #init} once from the mod constructor.
 */
public final class Platform {

	/** Handlers for packets from the server, filled in by the client side only. */
	public static final Map<CustomPacketPayload.Type<?>, BiConsumer<CustomPacketPayload, IPayloadContext>> CLIENT_HANDLERS =
			new ConcurrentHashMap<>();

	/** The player who is respawning, by UUID, between NeoForge's Clone and Respawn events. */
	private static final Map<UUID, Respawning> RESPAWNING = new ConcurrentHashMap<>();

	private record Respawning(ServerPlayer oldPlayer, boolean died) {}

	private record PendingDamage(net.minecraft.world.damagesource.DamageSource source, float base, float taken,
			boolean blocked) {}

	/** Damage taken during a hurt that has not finished yet. Server thread only. */
	private static final Map<LivingEntity, PendingDamage> PENDING = new java.util.IdentityHashMap<>();

	/** Called when {@code hurt} returns: announce the damage it did, unless the entity died of it. */
	public static void finishHurt(LivingEntity entity) {
		PendingDamage pending = PENDING.remove(entity);
		if (pending != null && !entity.isDeadOrDying()) {
			ServerLivingEntityEvents.AFTER_DAMAGE.invoker().afterDamage(entity, pending.source(), pending.base(),
					pending.taken(), pending.blocked());
		}
	}

	private Platform() {}

	public static void init(IEventBus modBus) {
		modBus.addListener(EventPriority.HIGH, RegisterEvent.class, Reg::onRegister);
		modBus.addListener(FMLCommonSetupEvent.class, event -> Reg.finish());
		modBus.addListener(RegisterPayloadHandlersEvent.class, Platform::payloads);

		IEventBus bus = NeoForge.EVENT_BUS;
		bus.addListener(ServerStartingEvent.class, e -> ServerLifecycleEvents.SERVER_STARTING.invoker().accept(e.getServer()));
		bus.addListener(ServerStartedEvent.class, e -> ServerLifecycleEvents.SERVER_STARTED.invoker().accept(e.getServer()));
		bus.addListener(ServerStoppingEvent.class, e -> ServerLifecycleEvents.SERVER_STOPPING.invoker().accept(e.getServer()));
		bus.addListener(ServerStoppedEvent.class, e -> {
			ServerLifecycleEvents.SERVER_STOPPED.invoker().accept(e.getServer());
			RESPAWNING.clear();
			PENDING.clear();
		});
		bus.addListener(ServerTickEvent.Pre.class, e -> ServerTickEvents.START_SERVER_TICK.invoker().onTick(e.getServer()));
		bus.addListener(ServerTickEvent.Post.class, e -> ServerTickEvents.END_SERVER_TICK.invoker().onTick(e.getServer()));
		bus.addListener(LevelTickEvent.Post.class, e -> {
			if (e.getLevel() instanceof ServerLevel level) {
				ServerTickEvents.END_WORLD_TICK.invoker().onTick(level);
			}
		});

		// Damage: cancelling the incoming event is "no damage at all".
		bus.addListener(EventPriority.HIGH, LivingIncomingDamageEvent.class, e -> {
			if (!e.getEntity().level().isClientSide && !ServerLivingEntityEvents.ALLOW_DAMAGE.invoker()
					.allowDamage(e.getEntity(), e.getSource(), e.getAmount())) {
				e.setCanceled(true);
			}
		});
		// After damage: noted here, and announced when the hurting is over (LivingEntityDamageMixin),
		// after knockback, unless the blow killed.
		bus.addListener(LivingDamageEvent.Post.class, e -> {
			LivingEntity entity = e.getEntity();
			if (entity.level().isClientSide) {
				return;
			}
			float taken = e.getNewDamage() + e.getReduction(DamageContainer.Reduction.ABSORPTION);
			float base = taken + e.getReduction(DamageContainer.Reduction.ARMOR)
					+ e.getReduction(DamageContainer.Reduction.ENCHANTMENTS) + e.getReduction(DamageContainer.Reduction.MOB_EFFECTS);
			boolean blocked = e.getBlockedDamage() > 0 && taken <= 0;
			PENDING.put(entity, new PendingDamage(e.getSource(), base, taken, blocked));
		});
		// Death. Whether a blow may kill is asked in LivingEntityDeathMixin, before any totem; the
		// rest see every death, unless another mod cancelled it.
		bus.addListener(EventPriority.LOWEST, LivingDeathEvent.class, e -> {
			if (!e.getEntity().level().isClientSide) {
				ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(e.getEntity(), e.getSource());
			}
		});

		bus.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> {
			if (e.getEntity() instanceof ServerPlayer player) {
				ServerPlayConnectionEvents.JOIN.invoker().onPlayReady(player.connection, null, player.getServer());
			}
		});
		bus.addListener(PlayerEvent.PlayerLoggedOutEvent.class, e -> {
			if (e.getEntity() instanceof ServerPlayer player) {
				ServerPlayerEvents.LEAVE.invoker().onLeave(player);
				ServerPlayConnectionEvents.DISCONNECT.invoker().onPlayDisconnect(player.connection, player.getServer());
				RESPAWNING.remove(player.getUUID());
			}
		});
		bus.addListener(PlayerEvent.Clone.class, e -> {
			if (e.getEntity() instanceof ServerPlayer newPlayer && e.getOriginal() instanceof ServerPlayer oldPlayer) {
				RESPAWNING.put(newPlayer.getUUID(), new Respawning(oldPlayer, e.isWasDeath()));
			}
		});
		bus.addListener(PlayerEvent.PlayerRespawnEvent.class, e -> {
			if (e.getEntity() instanceof ServerPlayer newPlayer) {
				Respawning old = RESPAWNING.remove(newPlayer.getUUID());
				if (old != null) {
					ServerPlayerEvents.AFTER_RESPAWN.invoker().afterRespawn(old.oldPlayer(), newPlayer, !old.died());
				}
			}
		});

		bus.addListener(EntityJoinLevelEvent.class, e -> {
			if (e.getLevel() instanceof ServerLevel level) {
				ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(e.getEntity(), level);
			}
		});
		bus.addListener(EntityLeaveLevelEvent.class, e -> {
			if (e.getLevel() instanceof ServerLevel level) {
				ServerEntityEvents.ENTITY_UNLOAD.invoker().onUnload(e.getEntity(), level);
			}
		});

		bus.addListener(RegisterCommandsEvent.class, e -> CommandRegistrationCallback.EVENT.invoker()
				.register(e.getDispatcher(), e.getBuildContext(), e.getCommandSelection()));
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void payloads(RegisterPayloadHandlersEvent event) {
		PayloadRegistrar registrar = event.registrar("1");
		for (PayloadTypeRegistry.Declared<?> declared : PayloadTypeRegistry.TO_SERVER) {
			CustomPacketPayload.Type type = declared.type();
			registrar.playToServer(type, declared.codec(), (payload, context) -> {
				ServerPlayNetworking.PlayPayloadHandler handler = ServerPlayNetworking.HANDLERS.get(type);
				if (handler != null && context.player() instanceof ServerPlayer player) {
					handler.receive((CustomPacketPayload) payload, new ServerPlayNetworking.Context(player, player.getServer()));
				}
			});
		}
		for (PayloadTypeRegistry.Declared<?> declared : PayloadTypeRegistry.TO_CLIENT) {
			CustomPacketPayload.Type type = declared.type();
			registrar.playToClient(type, declared.codec(), (payload, context) -> {
				BiConsumer<CustomPacketPayload, IPayloadContext> handler = CLIENT_HANDLERS.get(type);
				if (handler != null) {
					handler.accept((CustomPacketPayload) payload, context);
				}
			});
		}
	}
}
