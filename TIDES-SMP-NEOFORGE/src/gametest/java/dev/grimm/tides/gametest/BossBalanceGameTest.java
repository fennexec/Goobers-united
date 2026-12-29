package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.AbilityRegistry;
import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.AbilityState;
import dev.grimm.tides.ability.Loadout;
import dev.grimm.tides.ability.LoadoutService;
import dev.grimm.tides.config.TidesConfig;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.abilities.*;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Balance measurements against the three bosses. Every ability is used on its own, from a clean start,
 * on a motionless boss three blocks ahead, and the health it takes off is written to
 * {@code boss-balance.csv} with the cooldown it started and how long the effect was watched.
 * Results are for a person to read (see docs/BALANCE.md); the checks only guard against an ability
 * doing nothing at all.
 */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class BossBalanceGameTest {

	private static final Path RESULTS = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("boss-balance.csv");

	static {
		try {
			Files.deleteIfExists(RESULTS);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private final class Rig {
		final GameTestHelper context;
		final Arena arena;
		final ServerPlayer player;
		final Mob boss;
		final double bossZ;
		String result = "OK";
		long cooldownAtUse;

		Rig(GameTestHelper context, Arena arena, ServerPlayer player, Mob boss, double bossZ) {
			this.bossZ = bossZ;
			this.context = context;
			this.arena = arena;
			this.player = player;
			this.boss = boss;
		}

		/** The boss stays where it is: a Dragon perches (its parts only follow it while it ticks), the rest stand still. */
		void holdBoss() {
			var at = arena.at(0, bossZ);
			if (boss instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon) {
				var sitting = net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase.SITTING_SCANNING;
				if (dragon.getPhaseManager().getCurrentPhase().getPhase() != sitting) {
					dragon.getPhaseManager().setPhase(sitting);
				}
				boss.setNoAi(false);
			} else {
				boss.setNoAi(true);
			}
			boss.setNoGravity(true);
			boss.setDeltaMovement(0, 0, 0);
			boss.moveTo(at.x, at.y, at.z, 180, 0);
		}

		void putBack() {
			holdBoss();
			arena.place(player, 0, 0);
			player.setYRot(0);
			player.setYHeadRot(0);
			player.setXRot(0);
			player.setDeltaMovement(0, 0, 0);
		}

		void swing() {
			putBack();
			DuelSimulator.set(player, "attackStrengthTicker", 100);
			DuelSimulator.set(boss, "invulnerableTime", 0);
			player.attack(boss);
		}

		void use(Ability ability) {
			AbilityService.Result result = AbilityService.activate(player, AbilityRegistry.of(ability).slot());
			this.result = result.name();
			cooldownAtUse = AbilityService.cooldownRemaining(player, ability.id());
		}
	}

	private record Trial(String name, Ability ability, int window, Consumer<Rig> prepare, Consumer<Rig> fire,
			java.util.function.BiConsumer<Rig, Integer> tick) {}

	private static Trial ability(String name, Ability ability, int window) {
		return new Trial(name, ability, window, r -> {}, r -> r.use(ability), (r, t) -> {});
	}

	private static Trial withPrepare(Trial base, Consumer<Rig> prepare) {
		return new Trial(base.name, base.ability, base.window, prepare, base.fire, base.tick);
	}

	/** Five sword swings, 12 ticks apart. */
	private static final java.util.function.BiConsumer<Rig, Integer> SWINGS = (r, t) -> {
		if (t % 12 == 0 && t < 60) {
			r.swing();
		}
	};

	private static List<Trial> trials() {
		var gauge = (Consumer<Rig>) r -> dev.grimm.tides.platform.Attach.set(r.player, TidesAttachments.RESONANCE,
				dev.grimm.tides.patron.Resonance.max());
		List<Trial> t = new ArrayList<>();
		t.add(new Trial("sword", null, 60, r -> {}, r -> {}, SWINGS));
		t.add(new Trial("arbiter/keen_guard (5 parries, then swings)", Arbiter.KEEN_GUARD, 60,
				r -> dev.grimm.tides.platform.Attach.set(r.player, AbilityState.PARRIES, 5), r -> {}, SWINGS));
		t.add(new Trial("arbiter/primal_aspect (then swings)", Arbiter.PRIMAL_ASPECT, 60, gauge,
				r -> r.use(Arbiter.PRIMAL_ASPECT), SWINGS));
		t.add(ability("bulwark/windburst", Bulwark.WINDBURST, 80));
		t.add(new Trial("bulwark/sanctuary_dive (tap)", Bulwark.SANCTUARY_DIVE, 110, gauge, r -> {
			r.use(Bulwark.SANCTUARY_DIVE);
			AbilityService.release(r.player, AbilitySlot.ACTIVE);
		}, (r, tick) -> {
			// Mock players do not tick: keep the dive's start and its target in place.
			if (tick > 5 && tick < 100) {
				r.boss.setDeltaMovement(0, 0, 0);
			}
		}));
		t.add(ability("drifter/grapple_claw", Drifter.GRAPPLE_CLAW, 30));
		t.add(withPrepare(ability("drifter/siege_spike", Drifter.SIEGE_SPIKE, 30), gauge));
		t.add(new Trial("mirage/echo (after one sword hit)", Mirage.ECHO_SKILL, 30, Rig::swing, r -> r.use(Mirage.ECHO_SKILL),
				(r, tick) -> {}));
		t.add(new Trial("mirage/echo (after 5 sword hits)", Mirage.ECHO_SKILL, 30, r -> {
			for (int i = 0; i < 5; i++) {
				r.swing();
			}
		}, r -> r.use(Mirage.ECHO_SKILL), (r, tick) -> {}));
		t.add(withPrepare(ability("mirage/vanishing_act", Mirage.VANISHING_ACT, 20), gauge));
		t.add(ability("marauder/counterpunch", Marauder.COUNTERPUNCH, 50));
		t.add(withPrepare(ability("marauder/grave_banner (20 s)", Marauder.GRAVE_BANNER, 420), gauge));
		t.add(ability("farsight/mark_dash", Farsight.MARK_DASH, 30));
		t.add(withPrepare(ability("farsight/piercing_shot", Farsight.PIERCING_SHOT, 30), gauge));
		for (int residue = 0; residue <= 3; residue++) {
			int held = residue;
			t.add(withPrepare(ability("hermit/cocktail (" + held + " residue)", Hermit.COCKTAIL, 90),
					r -> dev.grimm.tides.platform.Attach.set(r.player, AbilityState.RESIDUES, held)));
		}
		t.add(withPrepare(ability("hermit/threaded_pages", Hermit.THREADED_PAGES, 30), gauge));
		return t;
	}

	private void run(GameTestHelper context, int height, EntityType<? extends Mob> type, String boss, double bossZ) {
		Arena arena = new Arena(context, height);
		ServerPlayer player = arena.player(0, 0);
		Mob mob = arena.mob(type, 0, bossZ);
		DuelSimulator.gear(player, DuelSimulator.Kit.NETHERITE);
		Rig rig = new Rig(context, arena, player, mob, bossZ);
		List<Trial> trials = trials();
		List<String> useless = new ArrayList<>();
		int[] at = {0};
		int[] since = {-1};
		float[] start = {0};
		context.onEachTick(() -> {
			if (at[0] >= trials.size()) {
				return;
			}
			Trial trial = trials.get(at[0]);
			if (since[0] < 0) {
				// Clean start: fresh boss, no cooldowns, nothing chosen but the ability under test.
				dev.grimm.tides.platform.Attach.remove(player, TidesAttachments.COOLDOWNS);
				dev.grimm.tides.platform.Attach.remove(player, TidesAttachments.COMBAT_UNTIL);
				dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, 0);
				AbilityState.set(player, dev.grimm.tides.ability.Windows.NONE);
				Loadout loadout = Loadout.EMPTY;
				if (trial.ability != null) {
					var entry = AbilityRegistry.of(trial.ability);
					loadout = loadout.learn(entry.id()).equip(entry.slot(), entry.id());
				}
				LoadoutService.set(player, loadout);
				AbilityService.tickPassive(player);
				mob.setHealth(mob.getMaxHealth());
				mob.setNoAi(true);
				rig.putBack();
				DuelSimulator.set(mob, "invulnerableTime", 0);
				mob.removeAllEffects();
				// A power-up from the last trial must not carry over.
				for (String id : new String[] {"arbiter_primal", "arbiter_primal_speed"}) {
					player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE).removeModifier(dev.grimm.tides.TidesSMP.id(id));
					player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED).removeModifier(dev.grimm.tides.TidesSMP.id(id));
				}
				dev.grimm.tides.patron.abilities.Marauder.class.getName();
				rig.result = "OK";
				rig.cooldownAtUse = 0;
				trial.prepare.accept(rig);
				start[0] = mob.getHealth();
				trial.fire.accept(rig);
				since[0] = 0;
			}
			int t = since[0];
			rig.holdBoss();
			trial.tick.accept(rig, t);
			// Mock players never tick: keep their hurt timers moving the way a real one would.
			if (t == trial.window) {
				float damage = start[0] - mob.getHealth();
				record(boss, trial, damage, rig.cooldownAtUse, rig.result,
						mob.position().subtract(arena.at(0, bossZ)).length(), player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));
				boolean noDamage = trial.name.startsWith("drifter/grapple") || trial.name.startsWith("mirage/vanishing")
						|| trial.name.startsWith("hermit/threaded");
				if (!noDamage && damage <= 0 || !rig.result.equals("OK") && !rig.result.equals("SUCCESS")) {
					useless.add(trial.name + " (" + rig.result + ", " + damage + ")");
				}
				at[0]++;
				since[0] = -1;
				if (at[0] >= trials.size()) {
					arena.check(useless.isEmpty(), boss + ": these abilities did nothing to it: " + useless);
					arena.finish();
				}
				return;
			}
			since[0]++;
		});
	}

	private static synchronized void record(String boss, Trial trial, float damage, long cooldownTicks, String result,
			double drift, double attack) {
		String line = String.format(java.util.Locale.ROOT, "%s,%s,%.2f,%.1f,%.2f,%s,%.1f,%.1f%n", boss, trial.name, damage,
				trial.window / 20.0, cooldownTicks / 20.0, result, drift, attack);
		try {
			Files.writeString(RESULTS, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@GameTest(template = "empty", timeoutTicks = 3600)
	public void bossBalanceWarden(GameTestHelper context) {
		run(context, 600, EntityType.WARDEN, "warden", 3);
	}

	@GameTest(template = "empty", timeoutTicks = 3600)
	public void bossBalanceWither(GameTestHelper context) {
		run(context, 620, EntityType.WITHER, "wither", 3);
	}

	@GameTest(template = "empty", timeoutTicks = 3600)
	public void bossBalanceEnderDragon(GameTestHelper context) {
		// Perched: its body (5 wide) starts about three and a half blocks ahead of the player.
		run(context, 640, EntityType.ENDER_DRAGON, "ender_dragon", 6);
	}

	@GameTest(template = "empty", timeoutTicks = 3600)
	public void bossBalanceEnderDragonPointBlank(GameTestHelper context) {
		run(context, 660, EntityType.ENDER_DRAGON, "ender_dragon_point_blank", 3);
	}
}
