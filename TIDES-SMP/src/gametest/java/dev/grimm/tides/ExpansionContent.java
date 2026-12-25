package dev.grimm.tides;

import dev.grimm.tides.ability.Targeting;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.content.TidesRegistries;
import dev.grimm.tides.domain.DomainStructure;
import dev.grimm.tides.domain.DomainStructures;
import dev.grimm.tides.mythic.FrameItem;
import dev.grimm.tides.mythic.FrameSlots;
import dev.grimm.tides.patron.Ability;
import dev.grimm.tides.patron.AbilityContext;
import dev.grimm.tides.patron.Patron;
import dev.grimm.tides.patron.TotemItem;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.resources.Identifier;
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
		private final Identifier id;
		public final List<AbilityContext> calls = new ArrayList<>();
		public final List<UUID> lost = new ArrayList<>();
		public List<LivingEntity> harmed = List.of();
		public List<LivingEntity> helped = List.of();

		RecordingAbility(String name) {
			id = Identifier.fromNamespaceAndPath("tides-test", name);
		}

		@Override
		public Identifier id() {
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

	public static TotemItem testTotem;
	public static TotemItem secondTotem;
	public static final Identifier FRAME = Identifier.fromNamespaceAndPath("tides-test", "frame");
	public static final Identifier STRUCTURE = Identifier.fromNamespaceAndPath("tides-test", "structure");
	public static FrameItem testFrame;

	@Override
	public void onInitialize() {
		Identifier patronId = Identifier.fromNamespaceAndPath("tides-test", "patron");
		Patron patron = Registry.register(TidesRegistries.PATRONS, patronId, new Patron(patronId, "Testing"));
		testTotem = TidesContent.registerTotem(Identifier.fromNamespaceAndPath("tides-test", "totem"), patron,
				new TotemItem.Abilities(PASSIVE, UTILITY, ACTIVE));
		secondTotem = TidesContent.registerTotem(Identifier.fromNamespaceAndPath("tides-test", "second_totem"),
				patron, TotemItem.Abilities.NONE);
		FrameSlots.register(FRAME);
		var frameKey = ResourceKey.create(Registries.ITEM, FRAME);
		testFrame = Registry.register(BuiltInRegistries.ITEM, frameKey, new FrameItem(new Item.Properties().setId(frameKey)));
		// Test-only structure: a single gold block. The real structure has not been designed.
		DomainStructures.register(new DomainStructure() {
			@Override
			public Identifier id() {
				return STRUCTURE;
			}

			@Override
			public boolean isComplete(ServerLevel level, BlockPos pos) {
				return level.getBlockState(pos).is(Blocks.GOLD_BLOCK);
			}
		});
	}
}
