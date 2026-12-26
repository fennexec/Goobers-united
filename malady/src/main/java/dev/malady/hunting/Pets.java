package dev.malady.hunting;

import dev.malady.Malady;
import dev.malady.hearth.Work;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** First aid for tame animals that were shot: with the right thing in the hand, used on them. By hand as for players, or in a hurry while sneaking. */
public final class Pets {
	private static final double REACH = 3.5;
	private static final float IN_A_HURRY = 0.5f;
	/** By hand, nobody is faster than this, in ticks. */
	private static final int SHORTEST = 20;

	/** What the client told about the work that is going on, or null. */
	private static final AttachmentType<Float> RESULT = AttachmentRegistry.create(Malady.id("pet_result"));
	private static final AttachmentType<PetHurt> HURT = AttachmentRegistry.create(Malady.id("pet_hurt"), builder -> builder.syncWith(PetHurt.STREAM_CODEC, AttachmentSyncPredicate.all()));

	private Pets() {
	}

	static void register() {
		PayloadTypeRegistry.playC2S().register(PetResultPayload.TYPE, PetResultPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(PetResultPayload.TYPE, (payload, context) -> result(context.player(), payload.well()));
		UseEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
			if (hand != InteractionHand.MAIN_HAND || player.isSpectator() || Work.of(player) != null) {
				return InteractionResult.PASS;
			}
			Treatment treatment = fits(target, player.getMainHandItem());
			if (treatment == null) {
				return InteractionResult.PASS;
			}
			if (player instanceof ServerPlayer healer) {
				start(healer, (LivingEntity) target, treatment, player.isShiftKeyDown());
			}
			return InteractionResult.SUCCESS;
		});
	}

	static boolean tame(Entity body) {
		return body instanceof TamableAnimal pet && pet.isTame() || body instanceof AbstractHorse horse && horse.isTamed();
	}

	/** What is seen of a tame animal's wounds, or null; on both sides. */
	@Nullable
	public static PetHurt hurt(Entity body) {
		return body.getAttached(HURT);
	}

	static void show(LivingEntity body, @Nullable Wounded wounded) {
		PetHurt now = wounded == null || !body.isAlive() || !tame(body) ? null : new PetHurt(Math.round(wounded.blood()), wounded.needs());
		if (!java.util.Objects.equals(now, hurt(body))) {
			body.setAttached(HURT, now);
		}
	}

	/** What an item would do for a pet now, or null; on both sides. */
	@Nullable
	public static Treatment fits(Entity body, ItemStack stack) {
		PetHurt hurt = hurt(body);
		if (hurt == null || stack.isEmpty() || !body.isAlive()) {
			return null;
		}
		for (Treatment need : hurt.needs()) {
			if (stack.is(need.item())) {
				return need;
			}
		}
		return hurt.needs().contains(Treatment.BANDAGE) && stack.is(Treatment.RAG.item()) ? Treatment.RAG : null;
	}

	private static void start(ServerPlayer healer, LivingEntity pet, Treatment treatment, boolean quick) {
		healer.removeAttached(RESULT);
		Work.start(healer, quick ? Work.Kind.TEND : Work.Kind.CARE, pet.blockPosition(), () -> {
			if (quick) {
				finish(healer, pet, treatment, IN_A_HURRY);
			}
		}, time -> {
			if (!pet.isAlive() || pet.isRemoved() || healer.distanceTo(pet) > REACH || !treatment.equals(fits(pet, healer.getMainHandItem()))) {
				Work.stop(healer);
				healer.displayClientMessage(Component.translatable("malady.treat.interrupted"), true);
				return;
			}
			if (pet instanceof Mob mob) { // it holds still
				mob.getNavigation().stop();
				mob.getLookControl().setLookAt(healer);
			}
			if (time % 20 == 5) {
				pet.level().playSound(null, pet.blockPosition(), Treating.sound(treatment), SoundSource.PLAYERS, 0.5f, 0.9f + 0.2f * healer.getRandom().nextFloat());
			}
			Float well = healer.getAttached(RESULT);
			if (!quick && well != null && time >= SHORTEST) {
				finish(healer, pet, treatment, well);
				Work.stop(healer);
			}
		});
	}

	/** What a player who treats a pet by hand tells. */
	static void result(ServerPlayer healer, float well) {
		Work.Doing doing = Work.of(healer);
		if (doing == null || doing.kind() != Work.Kind.CARE || healer.hasAttached(RESULT)) {
			return;
		}
		if (well >= 0) { // not NaN either
			healer.setAttached(RESULT, Math.min(1, well));
		} else {
			Work.stop(healer);
		}
	}

	private static void finish(ServerPlayer healer, LivingEntity pet, Treatment treatment, float well) {
		if (pet.isAlive() && treatment.equals(fits(pet, healer.getMainHandItem()))) {
			Treating.take(healer, treatment);
			Hunting.treat(pet, treatment, well);
			PetHurt left = hurt(pet);
			if (left == null || left.needs().isEmpty()) {
				healer.displayClientMessage(Component.translatable("malady.pet.saved", pet.getDisplayName()), true);
			}
		}
	}

}
