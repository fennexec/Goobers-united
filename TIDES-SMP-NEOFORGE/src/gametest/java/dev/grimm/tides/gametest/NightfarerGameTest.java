package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.ability.AbilityService.Result;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.equipment.TidesAttachments;
import dev.grimm.tides.patron.AbilitySlot;
import dev.grimm.tides.patron.Resonance;
import dev.grimm.tides.patron.abilities.Arbiter;
import dev.grimm.tides.patron.abilities.Bulwark;
import dev.grimm.tides.patron.abilities.Farsight;
import dev.grimm.tides.patron.abilities.Hermit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;

/** The Nightfarer-inspired classes: the Art gauge gate and each class's skill and ultimate. */
@net.neoforged.neoforge.gametest.GameTestHolder("tides")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public class NightfarerGameTest {

	/** Mock players do not tick, so the invulnerability after a hit never runs out by itself. */
	private static void clearIframes(net.minecraft.world.entity.LivingEntity player) {
		for (Class<?> type = player.getClass(); type != null; type = type.getSuperclass()) {
			try {
				var field = type.getDeclaredField("invulnerableTime");
				field.setAccessible(true);
				field.setInt(player, 0);
			} catch (NoSuchFieldException e) {
				// Not declared here: keep going up.
			} catch (IllegalAccessException e) {
				throw new AssertionError(e);
			}
		}
	}

	private static void fill(ServerPlayer player) {
		dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, Resonance.max());
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void ultimateNeedsAFullGaugeAndEmptiesIt(GameTestHelper context) {
		Arena arena = new Arena(context, 300);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.DRIFTER);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.NOT_READY, "An empty gauge allowed the ultimate");
		fill(player);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "A full gauge did not allow the ultimate");
		arena.check(Resonance.value(player) == 0, "The ultimate did not empty the gauge");
		// A skill never touches the gauge.
		fill(player);
		arena.check(arena.use(player, AbilitySlot.UTILITY) != Result.NO_ABILITY, "The skill was missing");
		arena.check(Resonance.full(player), "A skill spent the gauge");
		// An empty slot has nothing to use.
		dev.grimm.tides.ability.LoadoutService.set(player, dev.grimm.tides.ability.LoadoutService.loadout(player)
				.equip(AbilitySlot.ACTIVE, null));
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.NO_ABILITY, "An empty slot ran an ultimate");
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 200)
	public void arbiterParriesOnTimeAndOnlyHalvesAHeldBlock(GameTestHelper context) {
		Arena arena = new Arena(context, 315);
		ServerPlayer player = arena.player(0, 0);
		var attacker = arena.mob(EntityType.ZOMBIE, 0, 1.5);
		var target = arena.mob(EntityType.ZOMBIE, 0, 1.0);
		Arena.equip(player, TidesContent.ARBITER);
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
		var level = context.getLevel();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.NO_ABILITY, "The Arbiter has a skill key");
		float full = player.getHealth();
		// 1. Raised, and the blow lands a moment later: negated, and a charge.
		context.runAfterDelay(2, () -> player.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND));
		context.runAfterDelay(6, () -> player.hurt(level.damageSources().mobAttack(attacker), 6));
		context.runAfterDelay(9, () -> {
			arena.check(player.getHealth() == full, "A timed parry still hurt: " + player.getHealth());
			arena.check(Arbiter.charges(player) == 1, "The parry gave no charge: " + Arbiter.charges(player));
		});
		// 2. Held for a while, then hit: only half, and no charge.
		context.runAfterDelay(60, () -> {
			float before = player.getHealth();
			player.hurt(level.damageSources().mobAttack(attacker), 6);
			float lost = before - player.getHealth();
			arena.check(lost > 2.5F && lost < 3.5F, "A held block should halve the blow: lost " + lost);
			arena.check(Arbiter.charges(player) == 1, "A held block earned a charge: " + Arbiter.charges(player));
			// 3. The next blow spends the charge and throws the target back.
			player.stopUsingItem();
			target.setDeltaMovement(0, 0, 0);
			target.hurt(level.damageSources().playerAttack(player), 2);
			arena.check(Arbiter.charges(player) == 0, "The charge was not spent");
			arena.check(target.getDeltaMovement().length() > 1.0, "The knockback was weak: " + target.getDeltaMovement());
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void arbiterPrimalAspectNeedsGaugeAndBoostsDamage(GameTestHelper context) {
		Arena arena = new Arena(context, 320);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.ARBITER);
		fill(player);
		double before = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Primal Aspect failed");
		arena.check(Arbiter.primal(player), "Primal Aspect was not on");
		double after = player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE);
		arena.check(after > before * 1.3, "Damage did not rise: " + before + " to " + after);
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 140)
	public void bulwarkGaleTrapsEnemiesAndSanctuaryDiveLeaps(GameTestHelper context) {
		Arena arena = new Arena(context, 330);
		ServerPlayer player = arena.player(0, 0);
		var centre = arena.mob(EntityType.ZOMBIE, 0, 6);
		var side = arena.mob(EntityType.ZOMBIE, 3, 6);
		// Daylight must not burn it: that would change its health on its own.
		side.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
		Arena.equip(player, TidesContent.BULWARK);
		float before = side.getHealth();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The gale failed");
		context.runAfterDelay(25, () -> {
			// Pulled toward the middle (the other zombie, at x = 0) and hurt a little, often.
			arena.check(Math.abs(side.getX() - centre.getX()) < 1.5, "The gale did not drag toward its middle: " + side.position());
			arena.check(before - side.getHealth() >= 1.5, "The gale did too little damage: " + (before - side.getHealth()));
		});
		context.runAfterDelay(90, () -> {
			// Over after three seconds: no more damage.
			float after = side.getHealth();
			context.runAfterDelay(30, () -> {
				arena.check(side.getHealth() == after, "The gale outstayed its three seconds");
				dev.grimm.tides.platform.Attach.set(player, TidesAttachments.RESONANCE, Resonance.max());
				arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Sanctuary Dive failed");
				arena.check(Bulwark.diving(player), "The dive did not begin");
				arena.check(player.getDeltaMovement().y > 1, "The dive did not leave the ground");
				arena.finish();
			});
		});
	}

	@GameTest(template = "empty", timeoutTicks = 260)
	public void sanctuaryDiveTappedSmashesAndHeldShelters(GameTestHelper context) {
		Arena arena = new Arena(context, 230);
		ServerPlayer player = arena.player(0, 0);
		var tapTarget = arena.mob(EntityType.ZOMBIE, 2, 2);
		tapTarget.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
		// Now and then this zombie lost its helmet and burned in the daylight, which has nothing to do with the test.
		tapTarget.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100000, 0, false, false));
		Arena.equip(player, TidesContent.BULWARK);
		var level = context.getLevel();
		fill(player);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "The dive failed");
		// Tapped: released at once, before landing.
		dev.grimm.tides.ability.AbilityService.release(player, AbilitySlot.ACTIVE);
		float before = tapTarget.getHealth();
		context.runAfterDelay(95, () -> {
			arena.check(before - tapTarget.getHealth() >= 15, "The tapped dive did too little: " + (before - tapTarget.getHealth()));
			// Held: not released before landing.
			arena.place(player, 0, 0);
			tapTarget.setHealth(20);
			// The smash threw it far away: bring it back.
			tapTarget.setDeltaMovement(0, 0, 0);
			tapTarget.moveTo(arena.at(2, 2).x, arena.at(2, 2).y, arena.at(2, 2).z);
			fill(player);
			AbilityService.startCooldown(player, dev.grimm.tides.TidesSMP.id("bulwark/sanctuary_dive"), 0);
			arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "The held dive failed");
			context.runAfterDelay(95, () -> {
				arena.check(Bulwark.sheltered(tapTarget), "No Sanctuary stood after a held dive; diving=" + Bulwark.diving(player) + " onGround=" + player.onGround() + " pos=" + player.position() + " zombie=" + tapTarget.position());
				float sheltered = tapTarget.getHealth();
				var earlier = tapTarget.getLastDamageSource();
				arena.check(sheltered == 20, "Hurt before the Sanctuary stood: " + sheltered + " (last hurt by "
						+ (earlier == null ? "nothing" : earlier.getMsgId() + " from " + earlier.getEntity()) + ", fire "
						+ tapTarget.getRemainingFireTicks() + ", head " + tapTarget.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
						+ ", raining " + level.isRaining() + ", day time " + level.getDayTime() + ")");
				tapTarget.hurt(level.damageSources().playerAttack(player), 6);
				arena.check(tapTarget.getHealth() == sheltered, "Damage got through the Sanctuary: " + (sheltered - tapTarget.getHealth()));
				dev.grimm.tides.ability.AbilityService.release(player, AbilitySlot.ACTIVE);
				arena.check(!Bulwark.sheltered(tapTarget), "The Sanctuary outlived the key");
				arena.finish();
			});
		});
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void drifterGrapplesCheatsDeathAndSpikes(GameTestHelper context) {
		Arena arena = new Arena(context, 340);
		ServerPlayer player = arena.player(0, 0);
		var zombie = arena.mob(EntityType.ZOMBIE, 0, 8);
		Arena.equip(player, TidesContent.DRIFTER);
		var level = context.getLevel();
		// Let the new creature settle in the world first, as it always has in play.
		context.runAfterDelay(4, () -> {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Grapple Claw failed");
			arena.check(zombie.getDeltaMovement().z < -0.3, "The zombie was not pulled: " + zombie.getDeltaMovement());
			AbilityService.startCooldown(player, dev.grimm.tides.patron.abilities.Drifter.GRAPPLE_CLAW.id(), 0);
			// The spike.
			fill(player);
			float before = zombie.getHealth();
			arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Siege Spike failed");
			arena.check(before - zombie.getHealth() >= 10, "The spike did too little: " + (before - zombie.getHealth()));
			// Second Wind.
			clearIframes(player);
			player.hurt(level.damageSources().generic(), 1000);
			arena.check(player.isAlive() && player.getHealth() > 0, "Second Wind did not save the Drifter");
			// A second deadly blow soon after is not saved: the long cooldown is running.
			arena.check(AbilityService.cooldownRemaining(player, dev.grimm.tides.TidesSMP.id("drifter/second_wind")) > 6000,
					"Second Wind did not start its long cooldown");
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void grapplingToABlockLeavesNoFallDamage(GameTestHelper context) {
		Arena arena = new Arena(context, 200);
		ServerPlayer player = arena.player(0, 0);
		var level = context.getLevel();
		net.minecraft.core.BlockPos wall = net.minecraft.core.BlockPos.containing(arena.at(0, 8).add(0, 1, 0));
		level.setBlock(wall, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
		Arena.equip(player, TidesContent.DRIFTER);
		float before = player.getHealth();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Grapple Claw failed; block "
				+ level.getBlockState(wall) + " at " + wall + " player " + player.position() + " eye "
				+ player.getEyePosition() + " look " + player.getLookAngle());
		arena.check(player.getDeltaMovement().z > 0.5, "The Drifter was not pulled to the block");
		player.hurt(level.damageSources().fall(), 12);
		arena.check(player.getHealth() == before, "A grappling Drifter took fall damage: " + player.getHealth());
		level.setBlock(wall, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void grappleDragsCreaturesToYouButYouToABoss(GameTestHelper context) {
		Arena arena = new Arena(context, 210);
		ServerPlayer player = arena.player(0, 0);
		var boss = arena.mob(EntityType.WITHER, 0, 8);
		// A Wither chooses targets for its heads without goals, so only no AI at all keeps it from flying at the player.
		boss.setNoAi(true);
		Arena.equip(player, TidesContent.DRIFTER);
		// Let the new creature settle in the world first, as it always has in play.
		context.runAfterDelay(4, () -> {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Grapple Claw failed on the boss");
			arena.check(player.getDeltaMovement().z > 0.5, "The Drifter was not pulled to the boss");
			arena.check(boss.getDeltaMovement().z > -0.1, "The boss was pulled to the Drifter: " + boss.getDeltaMovement());
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void grappledCreatureOnTheGroundReallyArrives(GameTestHelper context) {
		Arena arena = new Arena(context, 220);
		ServerPlayer player = arena.player(0, 0);
		var level = context.getLevel();
		// A real floor, and a zombie with gravity and no AI, like the ones on the course.
		for (int x = -2; x <= 4; x++) {
			for (int z = -2; z <= 14; z++) {
				level.setBlock(net.minecraft.core.BlockPos.containing(arena.at(x, z).add(0, -1, 0)),
						net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
			}
		}
		var zombie = context.spawnWithNoFreeWill(EntityType.ZOMBIE, new net.minecraft.world.phys.Vec3(1.5, 220 - 0.0, 9.5));
		zombie.setNoGravity(false);
		zombie.setNoAi(true);
		zombie.moveTo(arena.at(0, 9).x, arena.at(0, 9).y, arena.at(0, 9).z);
		Arena.equip(player, TidesContent.DRIFTER);
		double start = zombie.getZ();
		context.runAfterDelay(5, () -> {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Grapple Claw failed");
		});
		context.runAfterDelay(40, () -> {
			arena.check(start - zombie.getZ() > 3, "The zombie barely moved: from " + start + " to " + zombie.getZ());
			zombie.discard();
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void galeHoldsCreaturesWithNoAiOnTheGround(GameTestHelper context) {
		Arena arena = new Arena(context, 222);
		ServerPlayer player = arena.player(0, 0);
		var level = context.getLevel();
		for (int x = -4; x <= 6; x++) {
			for (int z = -2; z <= 14; z++) {
				level.setBlock(net.minecraft.core.BlockPos.containing(arena.at(x, z).add(0, -1, 0)),
						net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
			}
		}
		var side = context.spawnWithNoFreeWill(EntityType.ZOMBIE, new net.minecraft.world.phys.Vec3(4.5, 222, 8.5));
		side.setNoGravity(false);
		side.setNoAi(true);
		side.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
		side.moveTo(arena.at(3, 8).x, arena.at(3, 8).y, arena.at(3, 8).z);
		Arena.equip(player, TidesContent.BULWARK);
		// Aim at the ground ahead: the centre is where it lands, 8 blocks along.
		player.setXRot(10);
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The gale failed");
		double start = side.getX();
		context.runAfterDelay(40, () -> {
			arena.check(Math.abs(side.getX() - arena.at(0, 8).x) < Math.abs(start - arena.at(0, 8).x) - 1.0,
					"The gale did not move a creature with no AI: " + start + " to " + side.getX());
			side.discard();
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void mirageSlipsAHitEchoesAndVanishes(GameTestHelper context) {
		Arena arena = new Arena(context, 350);
		ServerPlayer player = arena.player(0, 0);
		ServerPlayer friend = arena.player(2, 0);
		arena.ally(player, friend);
		var zombie = arena.mob(EntityType.ZOMBIE, 0, 3);
		var attacker = arena.mob(EntityType.ZOMBIE, 0, -3);
		Arena.equip(player, TidesContent.MIRAGE);
		var level = context.getLevel();
		float before = player.getHealth();
		// Two charges: two blows are slipped, the third lands.
		for (int blow = 1; blow <= 2; blow++) {
			player.hurt(level.damageSources().mobAttack(attacker), 6);
			arena.check(player.getHealth() == before, "Blow " + blow + " was not slipped");
			clearIframes(player);
		}
		player.hurt(level.damageSources().mobAttack(attacker), 6);
		arena.check(player.getHealth() < before, "A third blow was slipped too, with two charges");
		// Echo.
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.FAILED, "Echo worked with nothing to echo");
		zombie.hurt(level.damageSources().playerAttack(player), 6);
		float mid = zombie.getHealth();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Echo failed after a hit");
		arena.check(mid - zombie.getHealth() >= 5.9F, "The echo did too little: " + (mid - zombie.getHealth()));
		// Vanish.
		fill(player);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Vanishing Act failed");
		arena.check(player.hasEffect(MobEffects.INVISIBILITY) && friend.hasEffect(MobEffects.INVISIBILITY),
				"The Mirage and its ally were not hidden");
		// Gone for real: other players are not sent it, and no creature can aggro on it.
		ServerPlayer stranger = arena.player(4, 0);
		arena.check(dev.grimm.tides.patron.abilities.Mirage.hiddenFrom(player, stranger), "A stranger can still see the Mirage");
		arena.check(!dev.grimm.tides.patron.abilities.Mirage.hiddenFrom(player, friend), "An ally lost sight of the Mirage");
		arena.check(!player.broadcastToPlayer(stranger), "The Mirage is still sent to a stranger");
		arena.check(player.broadcastToPlayer(friend), "The Mirage is not sent to its ally");
		zombie.setTarget(player);
		arena.check(zombie.getTarget() != player, "A creature took the vanished Mirage as a target");
		arena.check(!zombie.canAttack(player), "A creature may attack the vanished Mirage");
		arena.finish();
	}

	private static net.minecraft.world.entity.monster.Zombie dummy(Arena arena, double x, double z) {
		var zombie = arena.mob(EntityType.ZOMBIE, x, z);
		// Daylight must not burn it: that would change its health on its own.
		zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
		return zombie;
	}

	@GameTest(template = "empty", timeoutTicks = 120)
	public void marauderPunchesUnstoppablyAndRaisesABanner(GameTestHelper context) {
		Arena arena = new Arena(context, 240);
		ServerPlayer player = arena.player(0, 0);
		var zombie = dummy(arena, 0, 2);
		Arena.equip(player, TidesContent.MARAUDER);
		var level = context.getLevel();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Counterpunch failed");
		// While winding nothing can kill it.
		player.hurt(level.damageSources().generic(), 1000);
		arena.check(player.isAlive() && player.getHealth() >= 1, "The Marauder died while winding");
		float before = zombie.getHealth();
		context.runAfterDelay(30, () -> {
			arena.check(before - zombie.getHealth() >= 9, "The punch did too little: " + (before - zombie.getHealth()));
			// Banner: enemies inside lose health every second.
			player.setHealth(player.getMaxHealth());
			fill(player);
			zombie.setHealth(20);
			// The punch threw it far away: bring it back inside the banner.
			zombie.setDeltaMovement(0, 0, 0);
			zombie.moveTo(arena.at(0, 2).x, arena.at(0, 2).y, arena.at(0, 2).z);
			arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Grave Banner failed");
			context.runAfterDelay(70, () -> {
				arena.check(zombie.getHealth() <= 17, "The banner did not wear the zombie down: " + zombie.getHealth());
				arena.finish();
			});
		});
	}

	@GameTest(template = "empty", timeoutTicks = 120)
	public void farsightMarksAndPierces(GameTestHelper context) {
		Arena arena = new Arena(context, 241);
		ServerPlayer player = arena.player(0, 0);
		var near = dummy(arena, 0, 3);
		var far = dummy(arena, 0, 9);
		Arena.equip(player, TidesContent.FARSIGHT);
		var level = context.getLevel();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Mark Dash failed");
		arena.check(Farsight.marked(near), "The dash did not mark the zombie in its path");
		// Hit-immunity from the dash has to run out first, as in a real fight.
		context.runAfterDelay(26, () -> {
			float before = near.getHealth();
			near.hurt(level.damageSources().magic(), 10);
			arena.check(Farsight.markedBonus(near, 10) >= 10.9F, "The mark did not raise damage taken");
			arena.check(before - near.getHealth() > 10.2F, "A marked target took no extra: " + (before - near.getHealth()));
			arena.place(player, 0, 0);
			fill(player);
			near.setHealth(40);
			far.setHealth(40);
			float b1 = far.getHealth();
			float b2 = near.getHealth();
			arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Piercing Shot failed");
			arena.check(b1 - far.getHealth() >= 18 && b2 - near.getHealth() >= 18,
					"The shot did not pierce both: " + (b1 - far.getHealth()) + " and " + (b2 - near.getHealth()));
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 120)
	public void hermitGathersResidueCastsAndBrands(GameTestHelper context) {
		Arena arena = new Arena(context, 242);
		ServerPlayer player = arena.player(0, 0);
		var zombie = dummy(arena, 0, 4);
		Arena.equip(player, TidesContent.HERMIT);
		var level = context.getLevel();
		zombie.hurt(level.damageSources().playerAttack(player), 1);
		arena.check(Hermit.residues(player) >= 1, "No residue after a hit nearby");
		// Each number of residues leaves a different debuff.
		for (int residue = 1; residue <= 3; residue++) {
			zombie.removeAllEffects();
			zombie.clearFire();
			zombie.setHealth(20);
			AbilityService.startCooldown(player, dev.grimm.tides.TidesSMP.id("hermit/cocktail"), 0);
			dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.ability.AbilityState.RESIDUES, residue);
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Cocktail " + residue + " failed");
			boolean burning = zombie.getRemainingFireTicks() > 0;
			boolean slowed = zombie.hasEffect(MobEffects.MOVEMENT_SLOWDOWN);
			boolean weakened = zombie.hasEffect(MobEffects.WEAKNESS);
			arena.check(burning == (residue == 1) && slowed == (residue == 2) && weakened == (residue == 3),
					"Wrong debuff for " + residue + ": burning " + burning + " slowed " + slowed + " weakened " + weakened);
		}
		zombie.removeAllEffects();
		zombie.clearFire();
		zombie.setHealth(20);
		AbilityService.startCooldown(player, dev.grimm.tides.TidesSMP.id("hermit/cocktail"), 0);
		dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.ability.AbilityState.RESIDUES, 3);
		float before = zombie.getHealth();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Cocktail failed");
		arena.check(before - zombie.getHealth() >= 14, "The full cocktail did too little: " + (before - zombie.getHealth()));
		arena.check(Hermit.residues(player) == 0, "The cocktail kept the residue");
		// Threaded Pages: pain is shared between threaded enemies.
		var second = dummy(arena, 3, 4);
		zombie.setHealth(20);
		second.setHealth(20);
		fill(player);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Threaded Pages failed");
		context.runAfterDelay(26, () -> {
			zombie.hurt(level.damageSources().playerAttack(player), 10);
			arena.check(second.getHealth() <= 15.5F, "The pain was not shared: " + second.getHealth());
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 80)
	public void aCalledWardenNeitherDigsAwayNorTurnsOnItsOwner(GameTestHelper context) {
		Arena arena = new Arena(context, 253);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.WRAITH);
		dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.ability.AbilityState.KILLS,
				java.util.List.of(new dev.grimm.tides.patron.abilities.Wraith.Fallen("minecraft:warden", java.util.List.of())));
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Call the Fallen failed");
		var wardens = context.getLevel().getEntitiesOfClass(net.minecraft.world.entity.monster.warden.Warden.class,
				player.getBoundingBox().inflate(6));
		arena.check(wardens.size() == 1, "Called " + wardens.size() + " Wardens");
		var warden = wardens.getFirst();
		// As if a minute had passed with nothing to do, and the Warden had heard its owner.
		warden.getBrain().eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN);
		warden.increaseAngerAt(player, 100, false);
		context.runAfterDelay(2, () -> {
			arena.check(warden.isAlive() && warden.getBrain().hasMemoryValue(
					net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN), "The Warden is free to dig away");
			arena.check(warden.getEntityAngryAt().filter(angry -> angry == player).isEmpty(),
					"The Warden is still angry at its owner");
			warden.discard();
			arena.finish();
		});
	}

	@GameTest(template = "empty", timeoutTicks = 120)
	public void wraithCallsBackItsLastFiveKillsAndNobodyDiesInTheMarch(GameTestHelper context) {
		Arena arena = new Arena(context, 243);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.WRAITH);
		// Test players are kept between runs, with whatever the last run left in the pool.
		dev.grimm.tides.platform.Attach.remove(player, dev.grimm.tides.ability.AbilityState.KILLS);
		var level = context.getLevel();
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.FAILED, "It called nothing back with an empty pool");
		// A plain kill is not remembered: only a marked one joins the pool.
		var plain = arena.mob(EntityType.ZOMBIE, 3, 8);
		plain.hurt(level.damageSources().playerAttack(player), 1000);
		arena.check(dev.grimm.tides.patron.abilities.Wraith.recent(player).isEmpty(), "A plain kill joined the pool");
		// Seven marked kills: the pool holds five, each new one replacing the oldest.
		for (int i = 0; i < 7; i++) {
			var victim = arena.mob(EntityType.ZOMBIE, 0.5 * i, 8);
			arena.check(dev.grimm.tides.patron.abilities.Wraith.mark(player, victim), "The zombie could not be marked");
			arena.check(dev.grimm.tides.patron.abilities.Wraith.marked(victim), "The mark did not hold");
			// Every one carries a sword and wears a helmet: they must come back with them.
			victim.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
					new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
			victim.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
					new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_HELMET));
			victim.hurt(level.damageSources().playerAttack(player), 1000);
		}
		arena.check(dev.grimm.tides.patron.abilities.Wraith.recent(player).size() == 5,
				"It remembers " + dev.grimm.tides.patron.abilities.Wraith.recent(player).size());
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Call the Fallen failed");
		var box = player.getBoundingBox().inflate(6);
		long called = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, box).size();
		arena.check(called >= 5, "Only " + called + " were called back");
		var armed = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, box).stream()
				.filter(z -> z.getMainHandItem().is(net.minecraft.world.item.Items.IRON_SWORD)
						&& z.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(net.minecraft.world.item.Items.IRON_HELMET))
				.count();
		arena.check(armed >= 5, "Only " + armed + " came back with their weapon and armor");
		// The called-back creatures never turn on their Wraith, whatever they are made to target.
		var loyal = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, box);
		arena.check(!loyal.isEmpty(), "Nothing to test the loyalty of");
		for (var servant : loyal) {
			servant.setTarget(player);
			arena.check(servant.getTarget() != player, "A servant took its owner as a target");
			arena.check(!servant.canAttack(player), "A servant may attack its owner");
		}
		var wounded = player.getHealth();
		player.hurt(level.damageSources().mobAttack(loyal.getFirst()), 6);
		arena.check(player.getHealth() == wounded, "A servant hurt its owner");
		fill(player);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Immortal March failed");
		player.hurt(level.damageSources().generic(), 1000);
		arena.check(player.isAlive() && player.getHealth() >= 1, "The Wraith died in the march");
		// Whatever the Wraith strikes, the servants turn on at once.
		var foe = dummy(arena, 5, 0);
		foe.hurt(level.damageSources().playerAttack(player), 1);
		long hunting = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, box).stream()
				.filter(z -> z != foe && z.getTarget() == foe).count();
		arena.check(hunting >= 4, "Only " + hunting + " servants turned on what the Wraith struck");
		// Pressing the skill again recalls them, although it is still cooling down.
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The recall was refused during the cooldown");
		long left = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, box).stream()
				.filter(z -> z != foe).count();
		arena.check(left == 0, left + " servants were still out after the recall");
		level.getEntitiesOfClass(net.minecraft.world.entity.monster.Zombie.class, box).forEach(net.minecraft.world.entity.Entity::discard);
		arena.finish();
	}

	/** The speed of the arrow a player looses after holding a bow for this many ticks. */
	private static double arrowSpeed(GameTestHelper context, ServerPlayer player, int held) {
		var level = context.getLevel();
		var bow = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW);
		player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, bow);
		player.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW, 4));
		var box = player.getBoundingBox().inflate(4);
		level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class, box)
				.forEach(net.minecraft.world.entity.Entity::discard);
		((net.minecraft.world.item.BowItem) bow.getItem()).releaseUsing(bow, level, player, bow.getUseDuration(player) - held);
		return level.getEntitiesOfClass(net.minecraft.world.entity.projectile.AbstractArrow.class, box).stream()
				.mapToDouble(a -> a.getDeltaMovement().length()).max().orElse(0);
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void keenEyeDrawsFaster(GameTestHelper context) {
		Arena arena = new Arena(context, 244);
		ServerPlayer plain = arena.player(0, 0);
		ServerPlayer archer = arena.player(6, 0);
		Arena.equip(plain, TidesContent.ARBITER);
		double base = arrowSpeed(context, plain, 8);
		arena.check(base > 0, "The test bow loosed nothing");
		// Keen Eye alone, with another patron's skill and ultimate: the draw is quicker.
		Arena.equip(archer, TidesContent.ARBITER);
		dev.grimm.tides.ability.LoadoutService.set(archer, dev.grimm.tides.ability.LoadoutService.loadout(archer)
				.learn(dev.grimm.tides.patron.abilities.Farsight.KEEN_EYE.id())
				.equip(AbilitySlot.PASSIVE, dev.grimm.tides.patron.abilities.Farsight.KEEN_EYE.id()));
		double fast = arrowSpeed(context, archer, 8);
		arena.check(fast > base * 1.04, "Keen Eye was not quicker: " + fast + " after " + base);
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 100)
	public void piercingShotIsFiveBlocksWide(GameTestHelper context) {
		Arena arena = new Arena(context, 245);
		ServerPlayer player = arena.player(0, 0);
		var centre = dummy(arena, 0, 8);
		var inside = dummy(arena, 2.0, 12);
		var outside = dummy(arena, 4.5, 12);
		Arena.equip(player, TidesContent.FARSIGHT);
		fill(player);
		arena.check(arena.use(player, AbilitySlot.ACTIVE) == Result.SUCCESS, "Piercing Shot failed");
		arena.check(centre.getHealth() < 20 && inside.getHealth() < 20, "The shot missed one inside its width: centre "
				+ centre.getHealth() + " at " + centre.position().subtract(player.position()) + ", inside " + inside.getHealth()
				+ " at " + inside.position().subtract(player.position()) + ", player at " + player.position()
				+ " looking " + player.getLookAngle() + ", inside found " + (context.getLevel().getEntity(inside.getUUID()) != null)
				+ ", inside entity-ticking " + context.getLevel().isPositionEntityTicking(inside.blockPosition())
				+ ", inside chunk loaded " + context.getLevel().hasChunkAt(inside.blockPosition())
				+ ", found in box " + context.getLevel().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, inside.getBoundingBox()).size()
				+ ", block in the way: " + context.getLevel().clip(new net.minecraft.world.level.ClipContext(
						player.getEyePosition(), player.getEyePosition().add(player.getLookAngle().scale(48)),
						net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, player)).getType());
		arena.check(outside.getHealth() == 20, "The shot hit one well outside its width");
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 80)
	public void cooldownsAndLengthsFollowTheConfig(GameTestHelper context) {
		Arena arena = new Arena(context, 246);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK);
		var classes = dev.grimm.tides.config.TidesConfig.get().classes;
		double cooldown = classes.windburst;
		double gale = classes.galeSeconds;
		classes.windburst = 3.5;
		classes.galeSeconds = 1;
		try {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Windburst failed");
			long left = AbilityService.cooldownRemaining(player, dev.grimm.tides.TidesSMP.id("bulwark/windburst"));
			arena.check(left > 60 && left <= 70, "The cooldown ignored the config: " + left + " ticks");
		} finally {
			classes.windburst = cooldown;
			classes.galeSeconds = gale;
		}
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 120)
	public void theGaleStaysWhereItWasThrown(GameTestHelper context) {
		Arena arena = new Arena(context, 247);
		ServerPlayer player = arena.player(0, 0);
		var inside = dummy(arena, 0, 6);
		var elsewhere = dummy(arena, 20, 0);
		Arena.equip(player, TidesContent.BULWARK);
		context.runAfterDelay(4, () -> {
			arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "The gale failed");
			context.runAfterDelay(15, () -> {
				arena.check(inside.getHealth() < 20, "The gale did not hurt what was inside it");
				// The Bulwark walks to the other zombie: the gale does not go with it.
				arena.place(player, 20, 0);
				float kept = elsewhere.getHealth();
				context.runAfterDelay(20, () -> {
					arena.check(elsewhere.getHealth() == kept, "The gale followed the Bulwark");
					arena.finish();
				});
			});
		});
	}

	@GameTest(template = "empty", timeoutTicks = 80)
	public void aFullSetOfChargesIsSpentInOneBigKnockback(GameTestHelper context) {
		Arena arena = new Arena(context, 248);
		ServerPlayer player = arena.player(0, 0);
		var target = dummy(arena, 0, 1.2);
		Arena.equip(player, TidesContent.ARBITER);
		int max = dev.grimm.tides.config.TidesConfig.get().classes.parryMax;
		dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.ability.AbilityState.PARRIES, max);
		var level = context.getLevel();
		target.setDeltaMovement(0, 0, 0);
		target.hurt(level.damageSources().playerAttack(player), 2);
		arena.check(Arbiter.charges(player) == 0, "The full set was not spent");
		arena.check(target.getDeltaMovement().length() > 2.5, "A full strike threw too little: " + target.getDeltaMovement());
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 80)
	public void elixirsShortenCooldownsAndQuickenTheGauge(GameTestHelper context) {
		Arena arena = new Arena(context, 249);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK);
		dev.grimm.tides.platform.Attach.remove(player, dev.grimm.tides.ability.AbilityState.ELIXIR_COOLDOWN);
		dev.grimm.tides.platform.Attach.remove(player, dev.grimm.tides.ability.AbilityState.ELIXIR_CHARGE);
		var level = context.getLevel();
		var rule = dev.grimm.tides.content.TidesRules.CHARGE_SPEED;
		int before = level.getGameRules().getInt(rule);
		level.getGameRules().getRule(rule).set(100, level.getServer());
		// Gauge: 10 normally, 15 under an Attuned Soul.
		dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 0);
		dev.grimm.tides.patron.Resonance.gain(player, 10);
		arena.check(dev.grimm.tides.patron.Resonance.value(player) == 10, "Normal charge: " + dev.grimm.tides.patron.Resonance.value(player));
		var soul = new net.minecraft.world.item.ItemStack(TidesContent.ATTUNED_SOUL.get());
		soul.getItem().finishUsingItem(soul, level, player);
		dev.grimm.tides.platform.Attach.set(player, dev.grimm.tides.equipment.TidesAttachments.RESONANCE, 0);
		dev.grimm.tides.patron.Resonance.gain(player, 10);
		arena.check(dev.grimm.tides.patron.Resonance.value(player) == 15, "Attuned charge: " + dev.grimm.tides.patron.Resonance.value(player));
		level.getGameRules().getRule(rule).set(before, level.getServer());
		// Cooldown: Windburst is 14 s = 280 ticks, 196 under a Resonance in a Bottle.
		var bottle = new net.minecraft.world.item.ItemStack(TidesContent.RESONANCE_IN_A_BOTTLE.get());
		bottle.getItem().finishUsingItem(bottle, level, player);
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Windburst failed");
		long left = AbilityService.cooldownRemaining(player, dev.grimm.tides.TidesSMP.id("bulwark/windburst"));
		arena.check(left > 150 && left <= 200, "The elixir did not shorten the cooldown: " + left + " ticks");
		arena.finish();
	}

	/** A shield in the off hand, raised. Mock players do not tick, so it is raised past its short delay here. */
	private static void raiseShield(ServerPlayer player) {
		player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHIELD));
		player.startUsingItem(net.minecraft.world.InteractionHand.OFF_HAND);
		try {
			var field = net.minecraft.world.entity.LivingEntity.class.getDeclaredField("useItemRemaining");
			field.setAccessible(true);
			field.setInt(player, field.getInt(player) - 20);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	/** A zombie standing still that daylight cannot burn, with an axe if asked. */
	private static net.minecraft.world.entity.monster.Zombie zombie(Arena arena, double x, double z, boolean axe) {
		var zombie = arena.mob(EntityType.ZOMBIE, x, z);
		zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
				new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE_BUTTON));
		if (axe) {
			zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
					new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_AXE));
		}
		return zombie;
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void anAxeCannotDisableABulwarksShield(GameTestHelper context) {
		Arena arena = new Arena(context, 254);
		ServerPlayer bulwark = arena.player(0, 0);
		ServerPlayer drifter = arena.player(4, 0);
		var axe = zombie(arena, 0, 1.5, true);
		var otherAxe = zombie(arena, 4, 1.5, true);
		Arena.equip(bulwark, TidesContent.BULWARK);
		Arena.equip(drifter, TidesContent.DRIFTER);
		var level = context.getLevel();
		raiseShield(bulwark);
		raiseShield(drifter);
		arena.check(bulwark.isBlocking() && drifter.isBlocking(), "The shields were not raised");
		float full = bulwark.getHealth();
		bulwark.hurt(level.damageSources().mobAttack(axe), 6);
		drifter.hurt(level.damageSources().mobAttack(otherAxe), 6);
		arena.check(bulwark.getHealth() == full, "The Bulwark's shield did not block: " + bulwark.getHealth());
		// Anyone else's shield is disabled for a while, as usual.
		arena.check(!drifter.isUsingItem() && drifter.getCooldowns().isOnCooldown(net.minecraft.world.item.Items.SHIELD),
				"The axe did not disable the Drifter's shield");
		arena.check(bulwark.isBlocking() && !bulwark.getCooldowns().isOnCooldown(net.minecraft.world.item.Items.SHIELD),
				"The axe disabled the Bulwark's shield");
		// The setting turns it off.
		var classes = dev.grimm.tides.config.TidesConfig.get().classes;
		classes.unbreakableShield = false;
		try {
			clearIframes(bulwark);
			bulwark.hurt(level.damageSources().mobAttack(axe), 6);
		} finally {
			classes.unbreakableShield = true;
		}
		arena.check(!bulwark.isUsingItem() && bulwark.getCooldowns().isOnCooldown(net.minecraft.world.item.Items.SHIELD),
				"With unbreakableShield off, the axe did not disable the shield");
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void theThornwardBroochReturnsAShareOfWhatTheShieldBlocks(GameTestHelper context) {
		Arena arena = new Arena(context, 255);
		ServerPlayer player = arena.player(0, 0);
		var attacker = zombie(arena, 0, 1.5, false);
		Arena.equip(player, TidesContent.BULWARK);
		dev.grimm.tides.equipment.EquipmentService.set(player, dev.grimm.tides.equipment.EquipmentService.equipment(player)
				.withFrame(dev.grimm.tides.TidesSMP.id("frame_1"), new net.minecraft.world.item.ItemStack(
						TidesContent.FRAMES.get(dev.grimm.tides.frame.FrameEffect.THORNWARD_BROOCH).get())));
		var level = context.getLevel();
		raiseShield(player);
		float full = player.getHealth();
		float before = attacker.getHealth();
		player.hurt(level.damageSources().mobAttack(attacker), 10);
		float returned = before - attacker.getHealth();
		arena.check(player.getHealth() == full, "The shield did not block: " + player.getHealth());
		// 30% of the 10 blocked, a little less through the zombie's armour.
		arena.check(returned > 2.5F && returned <= 3.0F, "The Brooch should return 30% of the 10 blocked: " + returned);
		// A blow that gets through returns nothing.
		player.stopUsingItem();
		clearIframes(player);
		clearIframes(attacker);
		float now = attacker.getHealth();
		player.hurt(level.damageSources().mobAttack(attacker), 4);
		arena.check(player.getHealth() < full, "The unblocked blow did no damage");
		arena.check(attacker.getHealth() == now, "Damage taken was returned: " + (now - attacker.getHealth()));
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void craftedFramesWorkOnlyForTheirClass(GameTestHelper context) {
		Arena arena = new Arena(context, 251);
		ServerPlayer player = arena.player(0, 0);
		Arena.equip(player, TidesContent.BULWARK);
		var peg = new net.minecraft.world.item.ItemStack(TidesContent.FRAMES.get(dev.grimm.tides.frame.FrameEffect.BASTION_PEG).get());
		var fang = new net.minecraft.world.item.ItemStack(TidesContent.FRAMES.get(dev.grimm.tides.frame.FrameEffect.RENDING_FANG).get());
		var bone = new net.minecraft.world.item.ItemStack(TidesContent.FRAMES.get(dev.grimm.tides.frame.FrameEffect.HOLLOW_BONE).get());
		var equipment = dev.grimm.tides.equipment.EquipmentService.equipment(player)
				.withFrame(dev.grimm.tides.TidesSMP.id("frame_1"), peg)
				.withFrame(dev.grimm.tides.TidesSMP.id("frame_2"), fang)
				.withFrame(dev.grimm.tides.TidesSMP.id("frame_3"), bone);
		dev.grimm.tides.equipment.EquipmentService.set(player, equipment);
		arena.check(dev.grimm.tides.frame.Frames.active(player, dev.grimm.tides.frame.FrameEffect.BASTION_PEG), "Bastion Peg not active for a Bulwark");
		arena.check(!dev.grimm.tides.frame.Frames.active(player, dev.grimm.tides.frame.FrameEffect.RENDING_FANG), "A Drifter Frame worked for a Bulwark");
		arena.check(!dev.grimm.tides.frame.Frames.active(player, dev.grimm.tides.frame.FrameEffect.HOLLOW_BONE), "A Hermit Frame worked for a Bulwark");
		// Windburst is 14 s = 280 ticks; the Peg makes it 70%.
		arena.check(arena.use(player, AbilitySlot.UTILITY) == Result.SUCCESS, "Windburst failed");
		long left = AbilityService.cooldownRemaining(player, dev.grimm.tides.TidesSMP.id("bulwark/windburst"));
		arena.check(left > 150 && left <= 200, "The Peg did not shorten the cooldown: " + left);
		// Switch class to Hermit: the Hollow Bone now counts and the Peg does not.
		Arena.equip(player, TidesContent.HERMIT);
		dev.grimm.tides.equipment.EquipmentService.set(player, dev.grimm.tides.equipment.EquipmentService.equipment(player)
				.withFrame(dev.grimm.tides.TidesSMP.id("frame_1"), bone.copy()));
		arena.check(dev.grimm.tides.frame.Frames.active(player, dev.grimm.tides.frame.FrameEffect.HOLLOW_BONE), "Hollow Bone not active for a Hermit");
		dev.grimm.tides.ability.AttributeBonuses.apply(player);
		arena.check(player.getMaxHealth() >= 26, "Hollow Bone did not add hearts: " + player.getMaxHealth());
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void commandsGiveClassesFramesAndSettings(GameTestHelper context) {
		Arena arena = new Arena(context, 252);
		ServerPlayer player = arena.player(0, 0);
		var server = context.getLevel().getServer();
		String name = player.getGameProfile().getName();
		var source = server.createCommandSourceStack().withSuppressedOutput();
		server.getCommands().performPrefixedCommand(source, "tides class " + name + " wraith");
		var wraith = dev.grimm.tides.patron.abilities.Wraith.KIT;
		arena.check(dev.grimm.tides.ability.LoadoutService.has(player, wraith.passive())
				&& dev.grimm.tides.ability.LoadoutService.has(player, wraith.utility())
				&& dev.grimm.tides.ability.LoadoutService.has(player, wraith.active()),
				"class command: " + dev.grimm.tides.ability.LoadoutService.loadout(player));
		server.getCommands().performPrefixedCommand(source, "tides equip " + name + " tides:bulwark/windburst");
		arena.check(dev.grimm.tides.ability.LoadoutService.has(player, dev.grimm.tides.patron.abilities.Bulwark.WINDBURST)
				&& dev.grimm.tides.ability.LoadoutService.has(player, wraith.passive()), "equip command");
		server.getCommands().performPrefixedCommand(source, "tides forget " + name + " bulwark/windburst");
		arena.check(!dev.grimm.tides.ability.LoadoutService.loadout(player).knows(dev.grimm.tides.patron.abilities.Bulwark.WINDBURST.id())
				&& dev.grimm.tides.ability.LoadoutService.equipped(player, AbilitySlot.UTILITY) == null, "forget command");
		server.getCommands().performPrefixedCommand(source, "tides learn " + name + " all");
		arena.check(dev.grimm.tides.ability.LoadoutService.loadout(player).known().size()
				== dev.grimm.tides.ability.AbilityRegistry.all().size(), "learn all");
		server.getCommands().performPrefixedCommand(source, "tides frame " + name + " give faded_portrait");
		arena.check(dev.grimm.tides.frame.Frames.active(player, dev.grimm.tides.frame.FrameEffect.FADED_PORTRAIT), "frame command did not equip");
		server.getCommands().performPrefixedCommand(source, "tides frame " + name + " clear");
		arena.check(dev.grimm.tides.equipment.EquipmentService.equipment(player).frames().values().stream().allMatch(net.minecraft.world.item.ItemStack::isEmpty), "frame clear");
		server.getCommands().performPrefixedCommand(source, "tides resonance 7 " + name);
		arena.check(dev.grimm.tides.patron.Resonance.value(player) == 7, "resonance command");
		String error = dev.grimm.tides.config.TidesConfig.settings().containsKey("classes.spirit") ? null : "no classes.spirit setting";
		arena.check(error == null, String.valueOf(error));
		arena.check(dev.grimm.tides.config.TidesConfig.set("classes.nonsense", "1") != null, "a bad path was accepted");
		arena.check(dev.grimm.tides.config.TidesConfig.set("classes.spirit", "abc") != null, "a bad number was accepted");
		arena.finish();
	}

	@GameTest(template = "empty", timeoutTicks = 60)
	public void aSurfaceMarkFollowsTheTerrain(GameTestHelper context) {
		Arena arena = new Arena(context, 250);
		var level = context.getLevel();
		// A stone floor with a wall rising along one side and a pit in the corner.
		for (int x = 0; x < 9; x++) {
			for (int z = 0; z < 9; z++) {
				level.setBlock(net.minecraft.core.BlockPos.containing(arena.at(x, z).add(0, -1, 0)),
						net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
				if (z == 8) {
					for (int h = 0; h < 3; h++) {
						level.setBlock(net.minecraft.core.BlockPos.containing(arena.at(x, z).add(0, h, 0)),
								net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
					}
				}
			}
		}
		level.setBlock(net.minecraft.core.BlockPos.containing(arena.at(4, 6).add(0, -1, 0)),
				net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
		net.minecraft.world.phys.Vec3 landing = arena.at(3, 5.5);
		var start = dev.grimm.tides.vfx.SurfaceMark.surfaceAt(level, landing, null);
		arena.check(start != null && start.side() == net.minecraft.core.Direction.UP, "The floor was not found: " + start);
		var faces = dev.grimm.tides.vfx.SurfaceMark.spread(level, start, landing, 4);
		arena.check(faces.size() > 20, "The mark covered too little: " + faces.size());
		boolean allExposed = faces.stream().allMatch(f -> dev.grimm.tides.vfx.SurfaceMark.exposed(level, f));
		arena.check(allExposed, "A face of the mark was buried or hanging in the air");
		arena.check(faces.stream().anyMatch(f -> f.side() == net.minecraft.core.Direction.NORTH), "The mark did not climb the wall");
		arena.check(faces.stream().anyMatch(f -> f.side() != net.minecraft.core.Direction.UP
				&& f.side() != net.minecraft.core.Direction.NORTH), "The mark did not follow the pit down");
		// Nothing of it is inside the ground.
		arena.check(faces.stream().noneMatch(f -> level.getBlockState(f.pos().relative(f.side())).isCollisionShapeFullBlock(level,
				f.pos().relative(f.side()))), "A face sat inside terrain");
		arena.finish();
	}
}
