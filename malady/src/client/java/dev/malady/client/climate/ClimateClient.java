package dev.malady.client.climate;

import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.climate.Climate;
import dev.malady.climate.ClimateEffects;
import dev.malady.climate.Clothing;
import dev.malady.climate.Weather;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** How the weather looks and sounds: wind, breath in the cold air, dripping clothes, shivering, frost and heat before the eyes. */
public final class ClimateClient {
	private static final ResourceLocation FROST = ResourceLocation.withDefaultNamespace("textures/misc/powder_snow_outline.png");
	private static final ResourceLocation VIGNETTE = ResourceLocation.withDefaultNamespace("textures/misc/vignette.png");
	private static WindSound wind;

	private ClimateClient() {
	}

	public static void register() {
		WispParticle.register();
		ItemTooltipCallback.EVENT.register(ClimateClient::addTooltip);
		ClientTickEvents.END_CLIENT_TICK.register(ClimateClient::tick);
	}

	private static void tick(Minecraft client) {
		if (client.level == null || client.player == null) {
			wind = null;
			return;
		}
		if (client.isPaused()) {
			return;
		}
		LocalPlayer self = client.player;
		if (wind == null || wind.isStopped() || self.tickCount % 100 == 0 && !client.getSoundManager().isActive(wind)) {
			wind = new WindSound(self);
			client.getSoundManager().play(wind);
		}
		for (Player player : client.level.players()) {
			if (player.isAlive() && !player.isSpectator() && !player.isInvisible() && player.distanceToSqr(self) < 48 * 48) {
				boolean own = player == self && client.options.getCameraType().isFirstPerson();
				breathe(client, player, own);
				drip(client, player, own);
			}
		}
		blow(client, self);
		Body body = Bodies.get(self);
		if (!self.isAlive() || self.getAbilities().invulnerable) {
			return;
		}
		float chill = Climate.chill(body);
		if (chill > 0.15f && self.tickCount % (chill > 0.6f ? 90 : 170) == 0) {
			self.playSound(ClimateEffects.SHIVER, 0.25f + 0.4f * chill, 1);
		}
		if (Climate.heat(body) > 0.6f && self.tickCount % 24 == 0) {
			self.playSound(SoundEvents.WARDEN_HEARTBEAT, 0.4f, 1.1f);
		}
	}

	/** Sand and snow drift along the ground where the wind reaches it. */
	private static void blow(Minecraft client, LocalPlayer self) {
		float wind = Climate.around(self).wind();
		if (wind < 4) {
			return;
		}
		var random = self.getRandom();
		float angle = Weather.windAngle(client.level.getGameTime());
		int tries = Math.min(12, (int) wind);
		for (int i = 0; i < tries; i++) {
			int x = self.getBlockX() + random.nextInt(33) - 16;
			int z = self.getBlockZ() + random.nextInt(33) - 16;
			int y = client.level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
			if (Math.abs(y - self.getY()) > 10) {
				continue;
			}
			BlockState ground = client.level.getBlockState(new BlockPos(x, y - 1, z));
			boolean snow = ground.is(BlockTags.SNOW) || client.level.getBlockState(new BlockPos(x, y, z)).is(BlockTags.SNOW);
			if (snow || ground.is(BlockTags.SAND)) {
				double speed = wind * (0.02 + 0.015 * random.nextDouble());
				client.level.addParticle(snow ? ClimateEffects.BLOWN_SNOW : ClimateEffects.BLOWN_SAND, x + random.nextDouble(), y + 0.15 + 0.5 * random.nextDouble(), z + random.nextDouble(),
						speed * Mth.cos(angle), 0.004, speed * Mth.sin(angle));
			}
		}
	}

	/** Seen in the cold; faster after running. */
	private static void breathe(Minecraft client, Player player, boolean own) {
		float air = Climate.around(player).air();
		if (air > 6 || player.isUnderWater()) {
			return;
		}
		boolean out = Bodies.get(player).get(BodyStat.STAMINA) < 50 || player.isSprinting();
		int phase = Math.floorMod(player.tickCount + player.getId() * 17, out ? 28 : 64);
		if (phase < 8) {
			Vec3 look = player.getViewVector(1);
			// One's own must not cover the view
			Vec3 mouth = player.getEyePosition().add(look.scale(own ? 0.75 : 0.35)).add(0, own ? -0.38 : -0.16, 0);
			double speed = 0.02 + 0.006 * phase;
			client.level.addParticle(ClimateEffects.BREATH, mouth.x, mouth.y, mouth.z, look.x * speed + player.getDeltaMovement().x * 0.7, look.y * speed, look.z * speed + player.getDeltaMovement().z * 0.7);
		}
	}

	private static void drip(Minecraft client, Player player, boolean own) {
		float wet = Bodies.get(player).get(BodyStat.WETNESS);
		if (wet > 30 && !own && !player.isInWater() && player.getRandom().nextFloat() < (wet - 20) / 250) {
			var random = player.getRandom();
			client.level.addParticle(ParticleTypes.FALLING_WATER, player.getX() + (random.nextDouble() - 0.5) * 0.7, player.getY() + 0.2 + random.nextDouble() * 1.1,
					player.getZ() + (random.nextDouble() - 0.5) * 0.7, 0, 0, 0);
		}
	}

	/** Others see it too. */
	public static boolean shivers(Player player) {
		return Climate.chill(Bodies.get(player)) > 0.15f;
	}

	/** The view trembles a little, in blocks. */
	public static float tremble(Player player, float partialTick) {
		float chill = Climate.chill(Bodies.get(player));
		if (chill < 0.15f || player.getAbilities().invulnerable) {
			return 0;
		}
		float time = player.tickCount + partialTick;
		float comes = Math.max(0, Mth.sin(time * 0.07f) + 0.3f); // in waves
		return 0.006f * chill * comes * Mth.sin(time * 2.9f);
	}

	/** Frost at the edges, or their burning. */
	public static void overlay(GuiGraphics graphics, Body body, float time) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		float cold = Mth.clamp((36 - body.get(BodyStat.TEMPERATURE)) / 4, 0, 1);
		if (cold > 0.02f) {
			graphics.blit(RenderPipelines.GUI_TEXTURED, FROST, 0, 0, 0, 0, width, height, width, height, ARGB.white(0.85f * cold));
		}
		float hot = Mth.clamp((body.get(BodyStat.TEMPERATURE) - 37.8f) / 2.5f, 0, 1) * (0.85f + 0.15f * Mth.sin(time * 0.12f));
		if (hot > 0.02f) { // this pipeline takes light away: blue first, so the edges glow orange
			graphics.blit(RenderPipelines.VIGNETTE, VIGNETTE, 0, 0, 0, 0, width, height, width, height, ARGB.colorFromFloat(1, 0, 0.45f * hot, 0.9f * hot));
		}
	}

	/** What a piece of clothing is good for. */
	private static void addTooltip(ItemStack stack, Item.TooltipContext context, TooltipFlag flag, List<Component> lines) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null) {
			return;
		}
		Clothing.of(stack, client.level.registryAccess()).ifPresent(clothing -> {
			line(lines, "warmth", clothing.warmth(), 2.5f, ChatFormatting.GOLD);
			line(lines, "dryness", clothing.dryness(), 0.1f, ChatFormatting.BLUE);
		});
	}

	/** One to four plus signs. */
	private static void line(List<Component> lines, String what, float amount, float step, ChatFormatting colour) {
		if (amount > 0) {
			lines.add(Component.translatable("malady.clothing." + what).withStyle(ChatFormatting.GRAY)
					.append(Component.literal(" " + "+".repeat(Math.clamp((int) Math.ceil(amount / step), 1, 4))).withStyle(colour)));
		}
	}
}
