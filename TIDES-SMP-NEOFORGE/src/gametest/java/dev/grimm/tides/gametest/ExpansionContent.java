package dev.grimm.tides.gametest;

import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesRegistries;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Patron;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.minecraft.world.item.Item;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Test-only content added from outside the mod: another patron with three abilities and their
 * Glyphs, and a Frame. No core class knows about any of it. None of this is gameplay design.
 */
@Mod("tides_test")
public class ExpansionContent {

	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("tides_test");

	public static final class RecordingAbility implements Ability {
		private final ResourceLocation id;
		public final List<AbilityContext> calls = new ArrayList<>();
		public final List<UUID> lost = new ArrayList<>();
		public List<LivingEntity> harmed = List.of();
		public List<LivingEntity> helped = List.of();

		RecordingAbility(String name) {
			id = ResourceLocation.fromNamespaceAndPath("tides_test", name);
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
	public static final java.util.Map<ResourceLocation, DeferredItem<dev.grimm.tides.ability.GlyphItem>> GLYPHS =
			new java.util.LinkedHashMap<>();
	public static final ResourceLocation PATRON = ResourceLocation.fromNamespaceAndPath("tides_test", "patron");
	public static final ResourceLocation FRAME = ResourceLocation.fromNamespaceAndPath("tides_test", "frame");
	public static DeferredItem<FrameItem> testFrame;

	public ExpansionContent(IEventBus modBus) {
		Patron patron = dev.grimm.tides.platform.Reg.queue(TidesRegistries.PATRON_KEY, PATRON, new Patron(PATRON, "Testing"));
		TidesContent.registerKit(ITEMS, patron, new dev.grimm.tides.patron.Kit(PASSIVE, UTILITY, ACTIVE), GLYPHS);
		FrameSlots.register(FRAME);
		testFrame = ITEMS.register("frame", () -> new FrameItem(new Item.Properties()));
		ITEMS.register(modBus);
		// Minecraft 1.21.1 keeps PvP as a server setting, which the test server leaves off; the tests need it on.
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
				net.neoforged.neoforge.event.server.ServerStartedEvent.class, event -> {
					if (event.getServer() instanceof net.minecraft.gametest.framework.GameTestServer) {
						event.getServer().setPvpAllowed(true);
					}
				});
	}
}
