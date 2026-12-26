package dev.malady.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.Malady;
import dev.malady.client.animation.Stance;
import dev.malady.client.animation.Wound;
import dev.malady.client.screen.BodyScreen;
import dev.malady.client.screen.TreatmentScreen;
import dev.malady.body.Vitals;
import dev.malady.injury.BodyPart;
import dev.malady.injury.Trauma;
import dev.malady.treatment.Pulse;
import dev.malady.treatment.TreatPayload;
import dev.malady.treatment.TreatWork;
import dev.malady.treatment.Treating;
import dev.malady.treatment.Treatment;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Treating wounds on the client: the key for the body screen, the progress, and how far each player is in the pose. */
public final class TreatingClient {
	private static final float BLEND_PER_TICK = 0.2f;
	/** From the middle of an arm to its wrist, in pixels. */
	private static final float WRIST = 3.2f;
	/** What was felt is remembered for so many ticks. */
	private static final int REMEMBERED = 1200;

	/** What one has felt at someone's wrist, and when. */
	private record Felt(Pulse pulse, long at) {
	}

	private static final Map<Player, Felt> FELT = new WeakHashMap<>();

	/** How far below the middle of a body part a treatment is done, in pixels. */
	public static float lower(Treatment treatment) {
		return treatment == Treatment.PULSE ? WRIST : 0;
	}

	/** Whether that was only a moment ago. */
	public static boolean justFelt(Player patient) {
		Felt felt = FELT.get(patient);
		return felt != null && patient.level().getGameTime() - felt.at < 240;
	}

	/** What one has felt lately, or null. */
	public static Pulse felt(Player patient) {
		Felt felt = FELT.get(patient);
		return felt == null || patient.level().getGameTime() - felt.at > REMEMBERED ? null : felt.pulse;
	}

	/** After this nobody is moved any more. */
	private static final int STEP_TICKS = 25;

	/**
	 * How a player is posed.
	 *
	 * @param ticks      since the start
	 * @param weight     of the animation against the normal pose, 0 to 1
	 * @param wraps      or works at one point
	 * @param rightWorks which hand does the work
	 * @param item       in the working hand; may be empty
	 * @param part       that is treated
	 * @param work       what the hand does, if it is done by hand; else null
	 * @param at         the wound of another player in the world, or null
	 * @param wound      its place in pixels of the model, once it is about to be drawn
	 * @param hand       the place of the working hand in the same way, or null
	 * @param beat       while a pulse is felt: how much the fingers feel now, 0 to 1; else less than 0
	 */
	public record Pose(float ticks, float weight, Stance stance, boolean wraps, boolean rightWorks, ItemStack item, BodyPart part, Work work, Wound at,
			Vector3f wound, Vector3f hand, float beat) {
		public Vec3 place() {
			return at == null ? null : at.place();
		}

		/** Where the working hand is in the world, or null if it only looks busy. */
		public Vec3 handPlace() {
			return at == null || work == null ? null : at.hand(work.along, work.across, 0.5f + 2 * work.off);
		}

		public Pose inModel(Vector3f wound, Vector3f hand) {
			return new Pose(ticks, weight, stance, wraps, rightWorks, item, part, work, at, wound, hand, beat);
		}

		public boolean pulse() {
			return beat >= 0;
		}

		/** See {@link TreatingClient#lower}. */
		public float lower() {
			return pulse() ? WRIST : 0;
		}
	}

	/**
	 * What a hand does, moving smoothly.
	 *
	 * @param along    see {@link TreatWork}
	 * @param right    from the wound as the one who works sees it, in pixels of a skin
	 * @param off      how far from the wound, 0 to 1
	 */
	public record Work(float along, float across, float right, float lower, float off, float progress) {
		Work towards(Work next, float how) {
			return new Work(Mth.lerp(how, along, next.along), Mth.lerp(how, across, next.across), Mth.lerp(how, right, next.right),
					Mth.lerp(how, lower, next.lower), Mth.lerp(how, off, next.off), next.progress);
		}
	}

	/** A wound that is being treated; the place in the list, and how far it is, 0 to 1. */
	public record Live(int injury, Treatment treatment, float progress) {
	}

	/** The wounds of a player that someone is at. */
	public static List<Live> live(Player patient, float partialTick) {
		List<Live> live = new ArrayList<>();
		for (var entry : BLENDS.entrySet()) {
			Blend blend = entry.getValue();
			Treating.Active active = Treating.active(entry.getKey());
			if (active != null && active.patient() == patient.getId() && active.equals(blend.last) && entry.getKey().level() == patient.level()) {
				float progress = blend.work != null ? blend.work.progress
						: active.ticks() > 0 ? (patient.level().getGameTime() - active.startedAt() + partialTick) / active.ticks() : 0;
				live.add(new Live(active.injury(), active.treatment(), Mth.clamp(progress, 0, 1)));
			}
		}
		return live;
	}

	/** Upper ends of limbs are on the left or the right in the close-up; trunks are upright. */
	private static Work work(TreatWork work, BodyPart part, boolean self) {
		boolean trunk = part == BodyPart.HEAD || part == BodyPart.TORSO;
		int side = self && (part == BodyPart.RIGHT_ARM || part == BodyPart.RIGHT_LEG) ? -1 : 1;
		return new Work(work.along(), work.across(), trunk ? -work.across() : side * work.along(), trunk ? work.along() : side * work.across(), work.held() ? 0 : 1, work.progress());
	}

	public static final RenderStateDataKey<Pose> POSE = RenderStateDataKey.create(() -> "malady treating");
	public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Malady.id("malady"));
	private static final KeyMapping KEY = new KeyMapping("key.malady.body", InputConstants.KEY_H, CATEGORY);

	private static final class Blend {
		Treating.Active last;
		Stance stance;
		ItemStack item = ItemStack.EMPTY;
		float before;
		float now;
		/** Kept for the way back, when the patient may be gone. */
		Wound at;
		Work workBefore;
		/** Of the heart, 0 to 1 between two beats. */
		float beat;
		float beats;
		Work work;
	}

	private static final Map<Player, Blend> BLENDS = new WeakHashMap<>();
	/** What one is doing oneself, to open the screen again when it is done. */
	private static Treating.Active own;

	private TreatingClient() {
	}

	static void register() {
		KeyBindingHelper.registerKeyBinding(KEY);
		ClientPlayNetworking.registerGlobalReceiver(Pulse.TYPE, (pulse, context) -> {
			if (context.player().level().getEntity(pulse.patient()) instanceof Player patient) {
				FELT.put(patient, new Felt(pulse, patient.level().getGameTime()));
			}
		});
	}

	public static boolean isKey(net.minecraft.client.input.KeyEvent event) {
		return KEY.matches(event);
	}

	/** Asks the server to begin. In a hurry the screen closes, and one sees one's hands and what comes near; otherwise one does it by hand. */
	public static void treat(Player patient, int injury, Treatment treatment, boolean quick) {
		var wound = Trauma.injuries(patient).list().get(injury);
		ClientPlayNetworking.send(new TreatPayload(patient.getId(), injury, treatment, quick));
		Minecraft.getInstance().setScreen(quick ? null : new TreatmentScreen(patient, wound, treatment));
	}

	/** The same for the pulse, which needs no wound. */
	public static void feelPulse(Player patient, boolean quick) {
		ClientPlayNetworking.send(new TreatPayload(patient.getId(), -1, Treatment.PULSE, quick));
		Minecraft.getInstance().setScreen(quick ? null : new TreatmentScreen(patient));
	}

	/** Once a tick. */
	static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			own = null;
			return;
		}
		while (KEY.consumeClick()) {
			if (client.screen == null && !Trauma.collapsed(client.player) && !client.player.isSpectator() && Treating.active(client.player) == null) {
				Player patient = client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player other ? other : client.player;
				client.setScreen(new BodyScreen(patient));
			}
		}
		Treating.Active active = Treating.active(client.player);
		if (own != null && active == null) {
			boolean done = own.ticks() > 0 && client.level.getGameTime() - own.startedAt() >= own.ticks() - 1;
			if (done && client.screen == null && client.level.getEntity(own.patient()) instanceof Player patient && (own.treatment() == Treatment.PULSE || !Trauma.injuries(patient).list().isEmpty())) {
				client.setScreen(new BodyScreen(patient, own.part()));
			}
		}
		own = active;
		if (active != null) {
			stepUp(client.player, active);
		}
		for (Player player : client.level.players()) {
			blend(client, player);
		}
	}

	private static void blend(Minecraft client, Player player) {
		Treating.Active active = Treating.active(player);
		Blend blend = BLENDS.get(player);
		if (active == null && blend == null) {
			return;
		}
		if (blend == null) {
			blend = new Blend();
			BLENDS.put(player, blend);
		}
		if (active != null && !active.equals(blend.last)) {
			blend.last = active;
			blend.work = null;
			boolean lies = client.level.getEntity(active.patient()) instanceof AbstractClientPlayer patient && Wound.lies(patient);
			blend.stance = Stance.of(active.part(), active.patient() == player.getId(), lies);
			blend.item = active.treatment().item() == null ? ItemStack.EMPTY : new ItemStack(active.treatment().item());
		}
		if (active != null && active.treatment() == Treatment.PULSE && client.level.getEntity(active.patient()) instanceof Player patient) {
			blend.beats = Vitals.of(patient).pulse() / 1200f;
			blend.beat = (blend.beat + blend.beats) % 1;
		}
		if (active != null) {
			TreatWork told = client.player == player && client.screen instanceof TreatmentScreen screen ? screen.work() : Treating.work(player);
			Work next = told == null || active.ticks() > 0 ? null : work(told, active.part(), active.patient() == player.getId());
			blend.workBefore = blend.work == null ? next : blend.work;
			blend.work = next == null || blend.work == null ? next : blend.work.towards(next, 0.6f);
		} else {
			blend.workBefore = blend.work;
		}
		blend.before = blend.now;
		blend.now = Mth.clamp(blend.now + (active != null ? BLEND_PER_TICK : -BLEND_PER_TICK), 0, 1);
		if (active == null && blend.before == 0) {
			BLENDS.remove(player);
		}
	}

	/** A player's pose, or null for the normal one. */
	public static Pose pose(Player player, float partialTick) {
		Blend blend = BLENDS.get(player);
		if (blend == null || blend.last == null) {
			return null;
		}
		boolean self = blend.last.patient() == player.getId();
		if (!self && player.level().getEntity(blend.last.patient()) instanceof AbstractClientPlayer patient && Treating.active(player) != null) {
			Wound wound = Wound.find(patient, blend.last.part(), lower(blend.last.treatment()), chest(player, partialTick), partialTick);
			blend.at = wound == null ? blend.at : wound;
		}
		float weight = (float) Mth.smoothstep(Mth.lerp(partialTick, blend.before, blend.now));
		return new Pose(Math.max(0, player.level().getGameTime() - blend.last.startedAt() + partialTick), weight, blend.stance, blend.last.treatment().wraps(),
				Treating.rightWorks(player, self, blend.last.part()), blend.item, blend.last.part(),
				blend.work == null || blend.workBefore == null ? null : blend.workBefore.towards(blend.work, partialTick), self ? null : blend.at, null, null,
				blend.last.treatment() == Treatment.PULSE ? (float) Math.exp(-7 * ((blend.beat + blend.beats * partialTick) % 1)) : -1);
	}

	private static Vec3 chest(Player player, float partialTick) {
		return player.getPosition(partialTick).add(0, 1.2, 0);
	}

	/** Whoever treats an arm of this player: a place in the world to hold it out to, and how far it is held out. Or null. */
	public static Offered offered(Player patient, float partialTick) {
		for (var entry : BLENDS.entrySet()) {
			Blend blend = entry.getValue();
			Player healer = entry.getKey();
			if (blend.last != null && blend.last.patient() == patient.getId() && healer != patient && healer.level() == patient.level()
					&& (blend.last.part() == BodyPart.LEFT_ARM || blend.last.part() == BodyPart.RIGHT_ARM)) {
				return new Offered(chest(healer, partialTick).add(0, -0.15, 0), blend.last.part(), (float) Mth.smoothstep(Mth.lerp(partialTick, blend.before, blend.now)));
			}
		}
		return null;
	}

	public record Offered(Vec3 to, BodyPart arm, float weight) {
	}

	/** Goes up to the patient until the hands can reach the wound, and looks at it. After that one may look around. */
	private static void stepUp(LocalPlayer player, Treating.Active active) {
		if (active.patient() == player.getId() || player.level().getGameTime() - active.startedAt() > STEP_TICKS || !player.onGround()
				|| !(player.level().getEntity(active.patient()) instanceof AbstractClientPlayer patient)) {
			return;
		}
		Wound wound = Wound.find(patient, active.part(), lower(active.treatment()), chest(player, 1), 1);
		if (wound == null) {
			return;
		}
		Vec3 look = wound.place().subtract(player.getEyePosition());
		float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
		float pitch = (float) Math.toDegrees(-Math.atan2(look.y, look.horizontalDistance()));
		player.setYRot(player.getYRot() + 0.25f * Mth.wrapDegrees(yaw - player.getYRot()));
		player.setXRot(Mth.lerp(0.25f, player.getXRot(), Mth.clamp(pitch, -30, 55)));
		boolean lies = Wound.lies(patient);
		boolean arm = active.part() == BodyPart.LEFT_ARM || active.part() == BodyPart.RIGHT_ARM;
		Vec3 out = player.position().subtract(lies ? wound.place() : patient.position()).multiply(1, 0, 1).normalize();
		if (arm && !lies && wound.down().horizontalDistance() > 0.5) { // at the end of the arm that is held out
			out = wound.down().multiply(1, 0, 1).normalize();
		}
		Vec3 way = wound.place().add(out.scale(Stance.of(active.part(), false, lies).distance(active.part()))).subtract(player.position()).multiply(1, 0, 1);
		if (way.length() < 0.04) {
			return;
		}
		Vec3 step = way.scale(Math.min(1, 0.22 / way.length()));
		if (!player.level().noCollision(player, player.getBoundingBox().move(step.x, -0.6, step.z))) { // there is ground
			player.setDeltaMovement(step.x, player.getDeltaMovement().y, step.z);
		}
	}

	/** What one is doing and how far it is, above the hotbar. */
	static void renderProgress(GuiGraphics graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		Treating.Active active = client.player == null ? null : Treating.active(client.player);
		if (active == null || active.ticks() == 0 || client.options.hideGui) {
			return;
		}
		float done = Mth.clamp((client.level.getGameTime() - active.startedAt() + delta.getGameTimeDeltaPartialTick(false)) / active.ticks(), 0, 1);
		int x = graphics.guiWidth() / 2 - 50;
		int y = graphics.guiHeight() - 48;
		graphics.drawCenteredString(client.font, Component.translatable("malady.treat." + active.treatment().id()), graphics.guiWidth() / 2, y - 11, 0xFFFFFFFF);
		graphics.fill(x - 1, y - 1, x + 101, y + 4, 0xC0101010);
		graphics.fill(x, y, x + Math.round(100 * done), y + 3, 0xFFD8D2C4);
	}
}
