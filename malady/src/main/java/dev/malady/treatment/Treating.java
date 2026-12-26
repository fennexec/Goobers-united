package dev.malady.treatment;

import dev.malady.Malady;
import dev.malady.api.HealthEvents;
import dev.malady.body.Bodies;
import dev.malady.body.BodyStat;
import dev.malady.food.MaladyItems;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Dressing;
import dev.malady.injury.ForeignBody;
import dev.malady.injury.Injury;
import dev.malady.injury.InjuryType;
import dev.malady.injury.Trauma;
import dev.malady.wear.Wearing;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Treating wounds, one's own or another player's. It takes time; walking away or being hurt ends it, and then nothing is used up. */
public final class Treating {
	/** How far away another player may be. */
	public static final double REACH = 3.5;
	private static final float PAIN = 25;
	/** By hand, nobody is faster than this, and nobody may take longer than that. */
	private static final int SHORTEST = 20;
	private static final int LONGEST = 1800;
	private static final float IN_A_HURRY = 0.5f;

	/**
	 * What someone is doing now. Known to everyone near, for the animation.
	 *
	 * @param startedAt in game time
	 * @param ticks     that it takes, or 0 if it is done by hand and takes as long as it takes
	 * @param patient   entity id
	 * @param injury    its place in the list when it began, or -1 for the pulse
	 */
	public record Active(long startedAt, int ticks, int patient, int injury, BodyPart part, Treatment treatment) {
		static final StreamCodec<ByteBuf, Active> STREAM_CODEC = StreamCodec.composite(
				ByteBufCodecs.VAR_LONG, Active::startedAt, ByteBufCodecs.VAR_INT, Active::ticks, ByteBufCodecs.VAR_INT, Active::patient, ByteBufCodecs.VAR_INT, Active::injury,
				ByteBufCodecs.idMapper(i -> BodyPart.values()[Math.floorMod(i, BodyPart.values().length)], BodyPart::ordinal), Active::part,
				TreatPayload.TREATMENT, Active::treatment, Active::new);
	}

	/**
	 * @param from  where the player stood
	 * @param apart how far the patient was
	 * @param well  how well it was done, or null while the hands are at it
	 */
	private record Session(int injury, InjuryType type, Vec3 from, float apart, Float well) {
	}

	private static final AttachmentType<Active> ACTIVE = AttachmentRegistry.create(Malady.id("treating"), builder -> builder
			.syncWith(Active.STREAM_CODEC, AttachmentSyncPredicate.all()));
	private static final AttachmentType<TreatWork> WORK = AttachmentRegistry.create(Malady.id("treat_work"), builder -> builder
			.syncWith(TreatWork.CODEC, AttachmentSyncPredicate.all()));
	private static final AttachmentType<Session> SESSION = AttachmentRegistry.create(Malady.id("treating_session"));

	private Treating() {
	}

	public static void register() {
		PayloadTypeRegistry.playC2S().register(TreatPayload.TYPE, TreatPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(TreatPayload.TYPE, (payload, context) -> {
			if (context.player().level().getEntity(payload.patient()) instanceof ServerPlayer patient) {
				start(context.player(), patient, payload.injury(), payload.treatment(), payload.quick());
			}
		});
		PayloadTypeRegistry.playC2S().register(TreatResultPayload.TYPE, TreatResultPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(TreatResultPayload.TYPE, (payload, context) -> result(context.player(), payload.well()));
		PayloadTypeRegistry.playS2C().register(Pulse.TYPE, Pulse.CODEC);
		PayloadTypeRegistry.playC2S().register(TreatWork.TYPE, TreatWork.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(TreatWork.TYPE, (work, context) -> work(context.player(), work));
	}

	/** What a player's hand does while treating by hand, or null; on either side. */
	public static TreatWork work(Player player) {
		return player.getAttached(WORK);
	}

	/** Shown to everyone near. It changes nothing else, so a client may tell what it likes. */
	public static void work(ServerPlayer player, TreatWork work) {
		Session session = player.getAttached(SESSION);
		if (session != null && session.well == null) {
			player.setAttached(WORK, work);
		}
	}

	/** What a player is doing, or null; on either side. */
	public static Active active(Player player) {
		return player.getAttached(ACTIVE);
	}

	/** Whether a player has what a treatment takes; on either side. */
	public static boolean has(Player player, Treatment treatment) {
		return treatment.item() == null || player.hasInfiniteMaterials() || player.getInventory().contains(stack -> stack.is(treatment.item()));
	}

	public static boolean reaches(Player player, Player patient) {
		return player == patient || player.level() == patient.level() && player.distanceTo(patient) <= REACH;
	}

	/** Which hand does the work: the better one, but no arm can treat itself. */
	public static boolean rightWorks(Player player, boolean self, BodyPart part) {
		return self && part == BodyPart.LEFT_ARM || !(self && part == BodyPart.RIGHT_ARM) && player.getMainArm() == HumanoidArm.RIGHT;
	}

	/** Begins, if it is possible. */
	public static void start(ServerPlayer player, ServerPlayer patient, int index, Treatment treatment, boolean quick) {
		List<Injury> injuries = Trauma.injuries(patient).list();
		if (treatment == Treatment.PULSE) {
			if (active(player) == null && can(player, patient, treatment)) {
				begin(player, patient, -1, null, Pulse.arm(patient), treatment, quick);
			}
			return;
		}
		if (active(player) != null || index < 0 || index >= injuries.size() || !treatment.applies(injuries.get(index)) || !can(player, patient, treatment)) {
			return;
		}
		var obstacle = Operating.obstacle(player, patient, treatment);
		if (obstacle != null) {
			player.displayClientMessage(obstacle.text(), true);
			return;
		}
		if (treatment.surgical()) {
			Trauma.layDown(patient);
			patient.displayClientMessage(Component.translatable("malady.surgery.lie", player.getDisplayName()), true);
		}
		begin(player, patient, index, injuries.get(index).type(), injuries.get(index).part(), treatment, quick);
	}

	private static void begin(ServerPlayer player, ServerPlayer patient, int index, InjuryType type, BodyPart part, Treatment treatment, boolean quick) {
		// A hurt hand is slow
		BodyPart hand = rightWorks(player, player == patient, part) ? BodyPart.RIGHT_ARM : BodyPart.LEFT_ARM;
		int ticks = !quick ? 0 : Math.round(treatment.ticks() * (1 + 0.6f * Trauma.injuries(player).impairment(hand)));
		player.setAttached(SESSION, new Session(index, type, player.position(), player.distanceTo(patient), quick ? IN_A_HURRY : null));
		player.setAttached(ACTIVE, new Active(player.level().getGameTime(), ticks, patient.getId(), index, part, treatment));
		var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			speed.addOrUpdateTransientModifier(new AttributeModifier(Malady.id("treating"), -0.8, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}

	/** What a player who treats by hand tells: see {@link TreatResultPayload}. */
	public static void result(ServerPlayer player, float well) {
		Session session = player.getAttached(SESSION);
		if (session == null || session.well != null) {
			return;
		}
		if (well >= 0) { // not NaN either
			player.setAttached(SESSION, new Session(session.injury, session.type, session.from, session.apart, Math.min(well, 1)));
		} else {
			stop(player);
		}
	}

	private static boolean can(ServerPlayer player, ServerPlayer patient, Treatment treatment) {
		return player.isAlive() && patient.isAlive() && !Trauma.onBack(player) && !player.isSpectator() && !player.isSleeping()
				&& !patient.isSpectator() && reaches(player, patient) && has(player, treatment);
	}

	private static void stop(ServerPlayer player) {
		player.removeAttached(SESSION);
		player.removeAttached(ACTIVE);
		player.removeAttached(WORK);
		var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (speed != null) {
			speed.removeModifier(Malady.id("treating"));
		}
	}

	/** Called every tick for every player. */
	public static void tick(ServerPlayer player) {
		Session session = player.getAttached(SESSION);
		Active active = active(player);
		if (session == null || active == null) {
			return;
		}
		if (!(player.level().getEntity(active.patient) instanceof ServerPlayer patient) || !can(player, patient, active.treatment)
				|| Operating.obstacle(player, patient, active.treatment == Treatment.OPEN ? Treatment.SEW : active.treatment) != null || left(player, patient, session) || attacked(player)) {
			stop(player);
			player.displayClientMessage(Component.translatable("malady.treat.interrupted"), true);
			return;
		}
		long time = player.level().getGameTime() - active.startedAt;
		if (time % 20 == 5 && (active.treatment != Treatment.PULSE || time == 5)) { // who feels it is quiet
			player.level().playSound(null, patient.blockPosition(), sound(active.treatment), SoundSource.PLAYERS, 0.5f, 0.9f + 0.2f * player.getRandom().nextFloat());
		}
		if (active.treatment.surgical() && time % 100 == 0) {
			Trauma.layDown(patient);
		}
		if (session.well == null && time > LONGEST) {
			stop(player);
		} else if (session.well != null && time >= Math.max(SHORTEST, active.ticks)) {
			finish(player, patient, session, active);
			stop(player);
		}
	}

	/** Going away ends it. Stepping up to a patient does not. */
	private static boolean left(ServerPlayer player, ServerPlayer patient, Session session) {
		return player == patient ? !player.position().closerThan(session.from, 0.75) : player.distanceTo(patient) > Math.max(1, session.apart) + 0.75;
	}

	/** Thirst, poison and the like do not disturb. */
	private static boolean attacked(ServerPlayer player) {
		return player.hurtTime > 0 && player.getLastDamageSource() != null && player.getLastDamageSource().getEntity() != null;
	}

	public static SoundEvent sound(Treatment treatment) {
		return switch (treatment) {
			case RINSE, DISINFECT -> SoundEvents.BOTTLE_EMPTY;
			case SALVE, POULTICE, HERB_SALVE -> SoundEvents.HONEY_BLOCK_SLIDE;
			case EXTRACT, PULL_OUT -> SoundEvents.SLIME_SQUISH_SMALL;
			case WARM -> SoundEvents.WOOL_STEP;
			case STITCH -> SoundEvents.SHEEP_SHEAR;
			case PACK -> SoundEvents.WOOL_PLACE;
			case OPEN -> SoundEvents.SLIME_SQUISH_SMALL;
			case CLAMP -> SoundEvents.CHAIN_PLACE;
			case SEW, CLOSE -> SoundEvents.SHEEP_SHEAR;
			case SEAL -> SoundEvents.HONEY_BLOCK_PLACE;
			case LISTEN, PRESS -> SoundEvents.WOOL_STEP;
			case RELIEVE -> SoundEvents.SLIME_SQUISH_SMALL;
			default -> SoundEvents.ARMOR_EQUIP_LEATHER.value();
		};
	}

	private static void finish(ServerPlayer player, ServerPlayer patient, Session session, Active active) {
		if (active.treatment == Treatment.PULSE) {
			Pulse pulse = Pulse.feel(patient, active.part, session.well);
			ServerPlayNetworking.send(player, pulse);
			player.displayClientMessage(pulse.text(), true);
			return;
		}
		int index = find(patient, session, active);
		if (index < 0) {
			return; // healed meanwhile
		}
		Treatment treatment = active.treatment;
		Injury before = Trauma.injuries(patient).list().get(index);
		boolean sterile = take(player, treatment);
		if (treatment == Treatment.UNDRESS) {
			give(player, new ItemStack(before.care().dressing() == Dressing.RAG ? MaladyItems.DIRTY_RAG : Items.AIR));
		} else if (treatment == Treatment.LOOSEN) {
			give(player, new ItemStack(MaladyItems.TOURNIQUET));
		} else if (treatment == Treatment.EXTRACT || treatment == Treatment.PULL_OUT) {
			if (before.care().stuck().body() == ForeignBody.ARROW) {
				patient.setArrowCount(Math.max(0, patient.getArrowCount() - 1));
			}
		}
		Injury ready = Wearing.wears(player, Wearing.COVERS_BREATH) ? unbreathed(before) : before;
		Injury after = treatment.apply(sterile ? sterilized(ready) : ready, session.well);
		if (treatment == Treatment.OPEN) {
			after = after.withCare(after.care().withInfection(after.care().infection() + Operating.germs(player, patient, sterile)));
		}
		Injury now = after;
		Trauma.change(patient, injuries -> injuries.with(index, now));
		if (treatment == Treatment.CLOSE) { // the cut itself has to heal
			Injury cut = Injury.fresh(InjuryType.LACERATION, before.part(), 25).withBleeding(0);
			Trauma.change(patient, injuries -> injuries.with(cut.withCare(cut.care().withCleaned(sterile ? 2 : 1, 0).withClosed(session.well))));
		}
		if (treatment.painful()) {
			Bodies.update(patient, body -> body.add(BodyStat.PAIN_RELIEF, -PAIN * (1.5f - session.well)));
		}
		if (treatment == Treatment.LISTEN || treatment == Treatment.PRESS) {
			player.displayClientMessage(after.known() ? Component.translatable("malady.examined", after.title()) : Component.translatable("malady.examined.nothing"), true);
		} else if (treatment == Treatment.RELIEVE) {
			player.level().playSound(null, patient.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.35f, 1.5f); // the air hisses out
		}
		HealthEvents.TREATED.invoker().treated(player, patient, treatment, before, after);
	}

	/** The wound that was chosen. Others may have healed, so it can have moved up in the list. */
	private static int find(ServerPlayer patient, Session session, Active active) {
		List<Injury> list = Trauma.injuries(patient).list();
		for (int i = Math.min(session.injury, list.size() - 1); i >= 0; i--) {
			Injury injury = list.get(i);
			if (injury.type() == session.type && injury.part() == active.part && active.treatment.applies(injury)) {
				return i;
			}
		}
		return -1;
	}

	/** Nothing sterile brings germs into a wound, and it takes some with it. */
	private static Injury sterilized(Injury injury) {
		return injury.open() ? injury.withCare(injury.care().withCleaned(1, 12)) : injury;
	}

	/** Whoever wears a mask does not breathe into the wound. */
	private static Injury unbreathed(Injury injury) {
		return injury.open() ? injury.withCare(injury.care().withCleaned(0, 6)) : injury;
	}

	/** Uses up what a treatment takes, something sterile first. Tells whether it was sterile. */
	public static boolean take(ServerPlayer player, Treatment treatment) {
		if (treatment.item() == null) {
			return false;
		}
		var inventory = player.getInventory();
		ItemStack used = ItemStack.EMPTY;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.is(treatment.item()) && (used.isEmpty() || stack.has(Kept.STERILE) && !used.has(Kept.STERILE))) {
				used = stack;
			}
		}
		boolean sterile = used.has(Kept.STERILE);
		if (player.hasInfiniteMaterials() || treatment.keeps()) {
			return sterile;
		}
		if (used.isDamageableItem()) {
			used.remove(Kept.STERILE);
			used.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
		} else {
			used.shrink(1);
		}
		inventory.setChanged();
		if (treatment == Treatment.RINSE) {
			give(player, new ItemStack(Items.GLASS_BOTTLE));
		}
		return sterile;
	}

	private static void give(ServerPlayer player, ItemStack stack) {
		if (!stack.isEmpty() && !player.getInventory().add(stack)) {
			player.drop(stack, false);
		}
	}
}
