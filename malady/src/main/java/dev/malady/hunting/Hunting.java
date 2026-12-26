package dev.malady.hunting;

import dev.malady.Balance;
import dev.malady.Malady;
import dev.malady.anatomy.Anatomy;
import dev.malady.anatomy.Organ;
import dev.malady.anatomy.Passage;
import dev.malady.hearth.Work;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;

/** Animals that are shot run, bleed and die by what was hit, and lie there until someone dresses them. */
public final class Hunting {
	/** Of its health: animals that had their brain hit drop at once. */
	private static final float AT_ONCE = 100;
	/** The part of the plain damage that animals take besides: the wounds do the rest. */
	private static final float SHOCK = 0.5f;
	/** And of their health, one hit takes no more than this. */
	private static final float MOST = 0.35f;
	/** Narrower ones, as chickens and rabbits, do not survive it that long. */
	private static final float SMALL = 0.5f;
	/** How deep an arrow goes, in blocks. */
	private static final double ARROW_DEPTH = 0.55;
	/** They run for so long after a shot, in ticks, and to the end if it hit something inside. */
	private static final int SCARED = 300;
	private static final double RUNS = 1.9;
	private static final double HERD = 14;
	/** Pets bleed as much, but lose only this part of the blood: there has to be time to help them. */
	private static final float PETS_LOSE = 0.2f;

	private static final AttachmentType<Wounded> WOUNDED = AttachmentRegistry.createPersistent(Malady.id("wounded"), Wounded.CODEC);
	private static final AttachmentType<Trail> TRAIL = AttachmentRegistry.create(Malady.id("trail"), builder -> builder.syncWith(Trail.STREAM_CODEC, AttachmentSyncPredicate.all()));
	private static final AttachmentType<Carcass> CARCASS = AttachmentRegistry.create(Malady.id("carcass"), builder -> builder
			.persistent(Carcass.CODEC).syncWith(Carcass.STREAM_CODEC, AttachmentSyncPredicate.all()));
	private static final ResourceKey<net.minecraft.world.damagesource.DamageType> BLEEDING = ResourceKey.create(Registries.DAMAGE_TYPE, Malady.id("bleeding"));

	/** Those that only have weak places. */
	private static final TagKey<EntityType<?>> BLOODLESS = TagKey.create(Registries.ENTITY_TYPE, Malady.id("bloodless"));
	/** What an animal can be dressed with: with a knife the hide stays whole, with others not. */
	private static final TagKey<Item> KNIVES = TagKey.create(Registries.ITEM, Malady.id("knives"));
	public static final Item KNIFE = knife();

	/** All that bleed and are loaded. */
	private static final Set<LivingEntity> HURT = java.util.Collections.newSetFromMap(new WeakHashMap<>());

	private Hunting() {
	}

	private static Item knife() {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Malady.id("hunting_knife"));
		return Registry.register(BuiltInRegistries.ITEM, key, new Item(new Item.Properties().setId(key).durability(120)));
	}

	public static void register() {
		HuntingSounds.register();
		Pets.register();
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof LivingEntity living && living.hasAttached(WOUNDED)) {
				HURT.add(living);
				show(living);
			}
		});
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> HURT.remove(entity));
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> HURT.clear());
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (LivingEntity each : HURT.isEmpty() ? List.<LivingEntity>of() : new ArrayList<>(HURT)) {
				if ((each.level().getGameTime() + each.getId()) % 20 == 0 && each.level() instanceof ServerLevel level && level.isPositionEntityTicking(each.blockPosition())) {
					second(each);
				}
			}
		});
		UseEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
			if (hand != InteractionHand.MAIN_HAND || player.isSpectator() || !(target instanceof LivingEntity body) || carcass(body) == null) {
				return InteractionResult.PASS;
			}
			if (player instanceof ServerPlayer hunter) {
				dress(hunter, body);
			}
			return InteractionResult.SUCCESS;
		});
	}

	// ------------------------------------------------------------------ on both sides

	/** What is told by a dead animal that can be dressed, or null. */
	@Nullable
	public static Carcass carcass(LivingEntity body) {
		return body.getAttached(CARCASS);
	}

	/** Whether it lies on its legs and cannot get up. */
	public static boolean down(Entity body) {
		Trail trail = trail(body);
		return trail != null && trail.down();
	}

	/** What is seen of a wounded creature, or null. */
	@Nullable
	public static Trail trail(Entity body) {
		return body.getAttached(TRAIL);
	}

	/** Whether something cuts an animal up, well or badly. */
	public static boolean cuts(ItemStack stack) {
		return stack.is(KNIVES) || stack.is(ItemTags.SWORDS);
	}

	// ------------------------------------------------------------------ being hit

	/**
	 * Something went through a creature that is no player. See {@link dev.malady.api.Health#struck}.
	 *
	 * @return the damage that is left to be done
	 */
	public static float struck(LivingEntity body, Entity hunter, Passage passage, Vec3 from, Vec3 way, float damage) {
		float worst = 1;
		for (Passage.Stretch stretch : passage.organs()) {
			worst = Math.max(worst, stretch.organ().gravity());
		}
		Anatomy anatomy = Anatomy.of(body);
		if (anatomy == null || passage.missed() || damage <= 0 || !body.isAlive() || body.isInvulnerable() || body.getType().is(BLOODLESS) || !(body.level() instanceof ServerLevel level) || !Balance.hunting(level)) {
			return damage * worst;
		}
		Matrix4d into = anatomy.body(body, body.position()).invert();
		Vec3 along = way.normalize();
		Vec3 place = hunter == null ? from : hunter.position();
		Shot shot = new Shot(point(into, from.add(along.scale(passage.in()))), point(into, from.add(along.scale(passage.out()))),
				passage.organs().stream().map(Passage.Stretch::organ).distinct().toList(), (float) place.distanceTo(body.position()));
		long now = level.getGameTime();
		Wounded before = body.getAttached(WOUNDED);
		body.setAttached(WOUNDED, (before == null ? Wounded.fresh(body.position(), now) : before)
				.with(shot, hunter instanceof Player ? Optional.of(hunter.getUUID()) : Optional.empty(), place, now));
		HURT.add(body);
		show(body);
		if (!(body instanceof Animal animal)) {
			return damage * worst;
		}
		for (Animal other : level.getEntitiesOfClass(Animal.class, body.getBoundingBox().inflate(HERD), other -> other != body && other.getType() == body.getType() && other.isAlive() && !tame(other))) {
			run(other, place);
		}
		if (passage.hits(Organ.BRAIN)) {
			return body.getMaxHealth() * AT_ONCE;
		}
		if (body.getBbWidth() < SMALL) {
			return damage * worst;
		}
		if (fleeing(animal)) {
			run(animal, place);
		}
		return Math.min(damage * SHOCK, body.getMaxHealth() * MOST);
	}

	/** An arrow or a trident is about to hurt someone. @return the damage that is left */
	public static float arrow(LivingEntity body, DamageSource source, float damage) {
		if (body instanceof Player || !(source.getDirectEntity() instanceof AbstractArrow arrow) || arrow.getDeltaMovement().lengthSqr() < 1.0E-4) {
			return damage;
		}
		Vec3 way = arrow.getDeltaMovement().normalize();
		Vec3 from = arrow.position().subtract(way.scale(3));
		Passage passage = Anatomy.passage(body, from, way);
		return passage == null || passage.missed() ? damage : struck(body, source.getEntity(), passage.until(passage.in() + ARROW_DEPTH), from, way, damage);
	}

	private static Vector3f point(Matrix4d into, Vec3 place) {
		return new Vector3f(into.transformPosition(new Vector3d(place.x, place.y, place.z)));
	}

	/** Slows it down, and tells the clients what they see. */
	private static void show(LivingEntity body) {
		Wounded wounded = body.getAttached(WOUNDED);
		Trail trail = wounded == null || !body.isAlive() ? null : wounded.trail(body instanceof Animal);
		if (!java.util.Objects.equals(trail, body.getAttached(TRAIL))) {
			body.setAttached(TRAIL, trail);
		}
		Pets.show(body, wounded);
		var speed = body.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			if (wounded == null) {
				speed.removeModifier(Malady.id("wounded"));
			} else {
				speed.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("wounded"), -(body instanceof Animal ? wounded.down() ? 1 : wounded.slowed() : Math.min(0.6f, wounded.slowed())), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			}
		}
	}

	private static boolean tame(LivingEntity body) {
		return Pets.tame(body);
	}

	/** First aid for one that is hurt. */
	static void treat(LivingEntity body, Treatment treatment, float well) {
		Wounded wounded = body.getAttached(WOUNDED);
		if (wounded != null) {
			body.setAttached(WOUNDED, wounded.treated(treatment, well));
			show(body);
		}
	}

	/** Whether an animal still runs from who shot it. */
	public static boolean fleeing(PathfinderMob animal) {
		Wounded wounded = animal.getAttached(WOUNDED);
		return wounded != null && animal instanceof Animal && !tame(animal) && animal.getTarget() == null && !wounded.down() && (wounded.inside() > 1 || animal.level().getGameTime() - wounded.last() < SCARED);
	}

	/** Where to, or null if there is no way. */
	@Nullable
	public static Vec3 away(PathfinderMob animal) {
		Wounded wounded = animal.getAttached(WOUNDED);
		return wounded == null ? null : away(animal, wounded.from());
	}

	/** Less far where it is narrow. */
	@Nullable
	private static Vec3 away(PathfinderMob animal, Vec3 from) {
		for (int far : new int[] {18, 9, 5}) {
			Vec3 to = DefaultRandomPos.getPosAway(animal, far, 7, from);
			if (to != null) {
				return to;
			}
		}
		return null;
	}

	private static void run(PathfinderMob animal, Vec3 from) {
		Vec3 to = away(animal, from);
		if (to != null) {
			animal.getNavigation().moveTo(to.x, to.y, to.z, RUNS);
		}
	}

	/** Once a second for each that is hurt. */
	static void second(LivingEntity body) {
		Wounded wounded = body.getAttached(WOUNDED);
		if (wounded == null || !body.isAlive() || body.isRemoved()) {
			HURT.remove(body);
			return;
		}
		wounded = wounded.second(tame(body) ? PETS_LOSE : 1);
		if (wounded.healed()) {
			body.removeAttached(WOUNDED);
			HURT.remove(body);
			show(body);
			return;
		}
		body.setAttached(WOUNDED, wounded);
		show(body);
		if (wounded.blood() <= 0 && body.level() instanceof ServerLevel level) {
			wounded.hunter().ifPresent(hunter -> body.setLastHurtByPlayer(hunter, 100));
			body.invulnerableTime = 0;
			body.hurtServer(level, new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(BLEEDING)), Float.MAX_VALUE);
		} else if (body instanceof Animal animal && fleeing(animal) && animal.getNavigation().isDone()) {
			run(animal, wounded.from());
		}
	}

	// ------------------------------------------------------------------ the carcass

	/** How large the body is while it lies there, or null if it stands. */
	@Nullable
	public static EntityDimensions size(LivingEntity body) {
		Anatomy anatomy = carcass(body) == null ? null : Anatomy.of(body);
		return anatomy == null ? null : EntityDimensions.scalable((float) Math.max(anatomy.tall(), body.getType().getWidth()), (float) anatomy.thick()).scale(body.getScale());
	}

	/** Asked when a dead creature is about to drop its loot. What no player has shot drops it as ever, so that farms go on working. @return whether it lies there instead */
	public static boolean falls(LivingEntity body) {
		Wounded wounded = body.getAttached(WOUNDED);
		if (!(body instanceof Animal) || wounded == null || wounded.shots().isEmpty() || wounded.hunter().isEmpty() || tame(body) || body.isBaby()) {
			return false;
		}
		int holes = wounded.shots().size();
		float meat = (wounded.hit(Organ.STOMACH, Organ.GUTS) ? 0.5f : 1) - 0.12f * (holes - 1);
		long now = body.level().getGameTime();
		body.setAttached(CARCASS, new Carcass(wounded.shots(), now, (float) body.position().distanceTo(wounded.first()), (int) (now - wounded.since()) / 20, Math.clamp(meat, 0.2f, 1), holes <= 2));
		body.removeAttached(TRAIL);
		body.refreshDimensions();
		return true;
	}

	/** Instead of the second after which the dead are gone. @return whether it stays */
	public static boolean rests(LivingEntity body) {
		Carcass carcass = carcass(body);
		if (carcass == null) {
			return false;
		}
		long age = body.level().getGameTime() - carcass.died();
		body.hurtTime = 0;
		body.deathTime = age > 40 ? 20 : Math.min(20, body.deathTime + 1); // who comes later does not see it fall
		if (body.deathTime < 3 || body.tickCount % 20 == 0) {
			body.refreshDimensions();
		}
		if (body.level() instanceof ServerLevel && age > Carcass.KEEPS) {
			gone(body);
		}
		return true;
	}

	/** Without a cloud: blood stays where it lay. */
	private static void gone(LivingEntity body) {
		body.remove(Entity.RemovalReason.KILLED);
	}

	private static void dress(ServerPlayer hunter, LivingEntity body) {
		if (!cuts(hunter.getMainHandItem())) {
			hunter.displayClientMessage(Component.translatable("malady.hunting.knife"), true);
			return;
		}
		Work.start(hunter, Work.Kind.DRESS, body.blockPosition(), () -> {
			if (!body.isRemoved() && carcass(body) != null) {
				boolean knife = hunter.getMainHandItem().is(KNIVES);
				gains(hunter, body, knife).forEach(stack -> body.spawnAtLocation(hunter.level(), stack));
				hunter.getMainHandItem().hurtAndBreak(1, hunter, EquipmentSlot.MAINHAND);
				gone(body);
			}
		}, time -> {
			if (time % 16 == 6) {
				body.level().playSound(null, body.blockPosition(), HuntingSounds.CUT, SoundSource.PLAYERS, 0.7f, 0.9f + 0.2f * body.getRandom().nextFloat());
			}
		});
	}

	/** What is gained from it: what Minecraft gives, more after a clean kill and less from a spoiled one. */
	static List<ItemStack> gains(ServerPlayer hunter, LivingEntity body, boolean knife) {
		Carcass carcass = carcass(body);
		ServerLevel level = hunter.level();
		body.setLastHurtByPlayer(hunter, 100);
		Map<Item, ItemStack> best = new HashMap<>();
		DamageSource source = level.damageSources().playerAttack(hunter);
		body.getLootTable().ifPresent(table -> {
			for (int roll = 0; roll < (carcass.clean() && knife ? 3 : 1); roll++) {
				Map<Item, ItemStack> found = new HashMap<>();
				body.dropFromLootTable(level, source, true, table, stack -> found.merge(stack.getItem(), stack, (a, b) -> {
					a.grow(b.getCount());
					return a;
				}));
				found.forEach((item, stack) -> best.merge(item, stack, (a, b) -> a.getCount() >= b.getCount() ? a : b));
			}
		});
		List<ItemStack> all = new ArrayList<>();
		for (ItemStack stack : best.values()) {
			boolean food = stack.has(DataComponents.FOOD);
			if (food) {
				stack.setCount(Math.max(1, Math.round(stack.getCount() * carcass.meat())));
			} else if (!carcass.hide() || !knife) {
				stack.setCount(stack.getCount() / 2);
			}
			if (!stack.isEmpty()) {
				all.add(stack);
			}
		}
		return all;
	}
}
