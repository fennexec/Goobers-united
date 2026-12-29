package dev.grimm.tides.lifesteal;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.ability.AttributeBonuses;
import dev.grimm.tides.ally.AllyService;
import dev.grimm.tides.combat.CombatTracker;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.data.SavedDataFiles;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.platform.ServerLivingEntityEvents;
import dev.grimm.tides.platform.ServerPlayerEvents;
import dev.grimm.tides.platform.Event;
import net.minecraft.resources.ResourceLocation;
import dev.grimm.tides.platform.ServerLifecycleEvents;
import dev.grimm.tides.platform.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Hearts move between players on PvP kills. They are a flat change to maximum health, so that
 * percentage bonuses apply on top. This is independent of abilities: a death that a Totem of Undying
 * or a rebirth prevents is simply not a death.
 */
public final class LifestealService {

	/** The vanilla base of 20 health; hearts are counted from here. */
	private static final int VANILLA_HEARTS = 10;

	private record Hit(UUID attacker, long time) {}

	/** The last player to damage each player. Not saved: it only matters for seconds. */
	private static final Map<UUID, Hit> LAST_HITS = new HashMap<>();
	private static boolean stopping;

	private LifestealService() {}

	public static void init() {
		dev.grimm.tides.platform.ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % 20 == 0) {
				refresh(server);
			}
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			stopping = false;
			SavedDataFiles.load(dev.grimm.tides.platform.DataStorage.of(server), dev.grimm.tides.platform.DataStorage.folder(server),
					LifestealLedger.TYPE.id(), LifestealLedger.TYPE, ledger -> {});
		});
		// Everyone "disconnects" when a server stops; that is nobody's combat log.
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> stopping = true);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> LAST_HITS.clear());
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> apply(listener.player));
		// Fabric copies saved player data to the new body in this same event, so this must run later.
		ResourceLocation afterDataCopy = TidesSMP.id("after_data_copy");
		ServerPlayerEvents.AFTER_RESPAWN.addPhaseOrdering(Event.DEFAULT_PHASE, afterDataCopy);
		ServerPlayerEvents.AFTER_RESPAWN.register(afterDataCopy, (oldPlayer, newPlayer, alive) -> {
			// Passive bonuses first, so that "full health" below means the right amount.
			AttributeBonuses.apply(newPlayer);
			apply(newPlayer);
			if (!alive) {
				newPlayer.setHealth(newPlayer.getMaxHealth());
			}
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			ServerPlayer attacker = CombatTracker.playerBehind(source);
			if (entity instanceof ServerPlayer victim && attacker != null && attacker != victim && base > 0) {
				LAST_HITS.put(victim.getUUID(), new Hit(attacker.getUUID(), victim.level().getGameTime()));
			}
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer victim) {
				died(victim, CombatTracker.playerBehind(source));
			}
		});
		// Not the networking disconnect event: that can fire on a network thread. This one runs on the
		// server thread, before the player is saved.
		ServerPlayerEvents.LEAVE.register(LifestealService::disconnected);
	}

	/** A death: credited to the killing player, or else to one who hit the victim just before. */
	static void died(ServerPlayer victim, ServerPlayer killer) {
		Hit hit = LAST_HITS.remove(victim.getUUID());
		if (killer == null || killer == victim) {
			killer = recent(victim, hit, TidesConfig.get().lifesteal.killCreditSeconds);
		}
		if (killer != null) {
			settle(killer, victim);
		}
	}

	/** Leaving in the middle of a fight costs what dying would have. */
	static void disconnected(ServerPlayer victim) {
		Hit hit = LAST_HITS.remove(victim.getUUID());
		int seconds = TidesConfig.get().lifesteal.combatLogSeconds;
		if (stopping || seconds <= 0 || !victim.isAlive()) {
			return;
		}
		ServerPlayer attacker = recent(victim, hit, seconds);
		if (attacker != null && settle(attacker, victim).movesHeart()) {
			attacker.sendSystemMessage(Component.translatable("message.tides.lifesteal.combat_log",
					victim.getDisplayName()));
		}
	}

	private static ServerPlayer recent(ServerPlayer victim, Hit hit, int seconds) {
		if (hit == null || victim.level().getGameTime() - hit.time() > seconds * 20L) {
			return null;
		}
		return victim.level().getServer().getPlayerList().getPlayer(hit.attacker());
	}

	/** Lifesteal runs when the setting and the {@code tides:lifesteal} game rule are both on. */
	public static boolean on(net.minecraft.server.level.ServerLevel level) {
		return TidesConfig.get().lifesteal.enabled
				&& level.getGameRules().getBoolean(dev.grimm.tides.content.TidesRules.LIFESTEAL);
	}

	/** Bring every player's maximum health in line with the game rule, which can change at any time. */
	public static void refresh(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			boolean has = player.getAttribute(Attributes.MAX_HEALTH).hasModifier(TidesSMP.id("lifesteal"));
			boolean wants = on(player.serverLevel()) && hearts(player) != VANILLA_HEARTS;
			if (has != wants) {
				apply(player);
			}
		}
	}

	/** Apply the rules to one kill. */
	public static LifestealRules.Outcome settle(ServerPlayer killer, ServerPlayer victim) {
		TidesConfig.Lifesteal rules = TidesConfig.get().lifesteal;
		// Creative and spectator players are left out altogether.
		if (!on(victim.serverLevel()) || killer == victim || !playing(killer) || !playing(victim)) {
			return LifestealRules.Outcome.DISABLED;
		}
		MinecraftServer server = victim.level().getServer();
		LifestealLedger ledger = ledger(server);
		long now = System.currentTimeMillis();
		long pairSince = now - rules.pairCooldownMinutes * 60_000L;
		long windowSince = now - rules.windowMinutes * 60_000L;
		ledger.prune(Math.min(pairSince, windowSince));
		UUID a = killer.getUUID();
		UUID b = victim.getUUID();
		var outcome = LifestealRules.judge(new LifestealRules.Kill(hearts(victim), hearts(killer),
				AllyService.get(server).areAllies(a, b) || ledger.partedSince(a, b, pairSince),
				sameAddress(killer.getIpAddress(), victim.getIpAddress()),
				victim.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) / (60 * 20),
				ledger.movedBetween(a, b, pairSince), ledger.losses(b, windowSince), ledger.gains(a, windowSince)),
				rules);

		if (outcome.movesHeart()) {
			setHearts(victim, hearts(victim) - 1);
			if (outcome == LifestealRules.Outcome.STEAL) {
				setHearts(killer, hearts(killer) + 1);
			} else {
				dropHeart(victim);
			}
			ledger.recordTransfer(a, b, now);
			dev.grimm.tides.platform.DataStorage.of(server).scheduleSave();
			TidesSMP.LOGGER.info("Lifesteal: {} took a heart from {} ({})", killer.getScoreboardName(),
					victim.getScoreboardName(), outcome);
			victim.sendSystemMessage(Component.translatable("message.tides.lifesteal.lost", killer.getDisplayName(),
					hearts(victim)));
			killer.sendSystemMessage(Component.translatable("message.tides.lifesteal."
					+ (outcome == LifestealRules.Outcome.STEAL ? "gained" : "dropped"), victim.getDisplayName(),
					hearts(killer)));
		} else if (outcome != LifestealRules.Outcome.DISABLED) {
			Component why = Component.translatable("message.tides.lifesteal.none."
					+ outcome.name().toLowerCase(Locale.ROOT));
			killer.sendSystemMessage(why);
			victim.sendSystemMessage(why);
		}
		return outcome;
	}

	private static boolean playing(ServerPlayer player) {
		GameType mode = player.gameMode.getGameModeForPlayer();
		return mode == GameType.SURVIVAL || mode == GameType.ADVENTURE;
	}

	/** Loopback is ignored: it means a test machine or a proxy, not one person. */
	static boolean sameAddress(String first, String second) {
		return first.equals(second) && !first.startsWith("127.") && !first.equals("0:0:0:0:0:0:0:1")
				&& !first.equals("::1") && !first.startsWith("<") && !first.equals("local");
	}

	public static LifestealLedger ledger(MinecraftServer server) {
		return dev.grimm.tides.platform.DataStorage.of(server).computeIfAbsent(LifestealLedger.TYPE);
	}

	public static int hearts(ServerPlayer player) {
		TidesConfig.Lifesteal rules = TidesConfig.get().lifesteal;
		return Math.clamp(dev.grimm.tides.platform.Attach.get(player, TidesAttachments.HEARTS, rules.startHearts), rules.minHearts,
				rules.maxHearts);
	}

	public static void setHearts(ServerPlayer player, int hearts) {
		TidesConfig.Lifesteal rules = TidesConfig.get().lifesteal;
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.HEARTS, Math.clamp(hearts, rules.minHearts, rules.maxHearts));
		apply(player);
	}

	/**
	 * Put the player's hearts into the maximum health attribute. The modifier is saved with the
	 * player, so current health above 20 survives a relog.
	 */
	private static void apply(ServerPlayer player) {
		AttributeInstance health = player.getAttribute(Attributes.MAX_HEALTH);
		int extra = on(player.serverLevel()) ? hearts(player) - VANILLA_HEARTS : 0;
		if (extra == 0) {
			health.removeModifier(TidesSMP.id("lifesteal"));
		} else {
			health.addOrReplacePermanentModifier(new AttributeModifier(TidesSMP.id("lifesteal"), extra * 2.0,
					AttributeModifier.Operation.ADD_VALUE));
		}
		if (player.getHealth() > player.getMaxHealth()) {
			player.setHealth(player.getMaxHealth());
		}
	}

	private static void dropHeart(ServerPlayer victim) {
		ItemEntity item = new ItemEntity(victim.level(), victim.getX(), victim.getY() + 0.5, victim.getZ(),
				new ItemStack(TidesContent.STOLEN_HEART.get()));
		item.setDefaultPickUpDelay();
		victim.level().addFreshEntity(item);
	}
}
