package dev.grimm.tides;

import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesRegistries;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Patron;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Test-only content added from outside the mod: a fifth patron with two Totems, abilities and a
 * Frame. No core class knows about any of it. None of this is gameplay design.
 */
public class ExpansionContent implements ModInitializer {

	public static final class RecordingAbility implements Ability {
		private final ResourceLocation id;
		public final List<AbilityContext> calls = new ArrayList<>();
		public final List<UUID> lost = new ArrayList<>();
		public List<LivingEntity> harmed = List.of();
		public List<LivingEntity> helped = List.of();

		RecordingAbility(String name) {
			id = ResourceLocation.fromNamespaceAndPath("tides-test", name);
		}

		@Override
		public ResourceLocation id() {
			return id;
		}

		@Override
		public int cooldownTicks(AbilityContext context) {
			return 100;
		}

		@Override
		public boolean activate(AbilityContext context) {
			calls.add(context);
			var area = context.player().getBoundingBox().inflate(4);
			harmed = Targeting.harmfulTargets(context.player(), area);
			helped = Targeting.beneficialTargets(context.player(), area);
			return true;
		}

		@Override
		public void tick(AbilityContext context) {
			calls.add(context);
		}

		@Override
		public void onLost(ServerPlayer player) {
			lost.add(player.getUUID());
		}
	}

	public static final RecordingAbility PASSIVE = new RecordingAbility("passive");
	public static final RecordingAbility UTILITY = new RecordingAbility("utility");
	public static final RecordingAbility ACTIVE = new RecordingAbility("active");

	/** The Glyphs of the test patron's abilities, by ability. */
	public static final java.util.Map<ResourceLocation, dev.grimm.tides.ability.GlyphItem> GLYPHS = new java.util.LinkedHashMap<>();
	public static final ResourceLocation PATRON = ResourceLocation.fromNamespaceAndPath("tides-test", "patron");
	public static final ResourceLocation FRAME = ResourceLocation.fromNamespaceAndPath("tides-test", "frame");
	public static FrameItem testFrame;

	@Override
	public void onInitialize() {
		Patron patron = Registry.register(TidesRegistries.PATRONS, PATRON, new Patron(PATRON, "Testing"));
		TidesContent.registerKit(patron, new dev.grimm.tides.patron.Kit(PASSIVE, UTILITY, ACTIVE), GLYPHS);
		FrameSlots.register(FRAME);
		var frameKey = ResourceKey.create(Registries.ITEM, FRAME);
		testFrame = Registry.register(BuiltInRegistries.ITEM, frameKey, new FrameItem(new Item.Properties().setId(frameKey)));
	}
}
