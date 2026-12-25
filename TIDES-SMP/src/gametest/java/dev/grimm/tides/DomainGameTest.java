package dev.grimm.tides;

import dev.grimm.tides.ability.AbilityService;
import dev.grimm.tides.content.TidesContent;
import dev.grimm.tides.domain.DomainService;
import dev.grimm.tides.domain.DomainService.PlaceResult;
import dev.grimm.tides.domain.DomainStorage;
import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.patron.AbilitySlot;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

/**
 * Charging, binding and the radius of Domains, using the test-only structure. The service is ticked
 * directly, so five minutes pass within one server tick.
 */
public class DomainGameTest {

	@GameTest
	public void domainLifecycle(GameTestHelper context) {
		var level = context.getLevel();
		var server = level.getServer();
		BlockPos relative = new BlockPos(1, 1, 1);
		BlockPos secondRelative = new BlockPos(3, 1, 3);
		BlockPos pos = context.absolutePos(relative);
		BlockPos second = context.absolutePos(secondRelative);
		DomainStorage storage = DomainService.storage(server);
		storage.removeAt(level.dimension(), pos);
		storage.removeAt(level.dimension(), second);

		ServerPlayer owner = TestPlayers.join(context);
		ServerPlayer other = TestPlayers.join(context);
		var id = ExpansionContent.STRUCTURE;

		ItemStack totem = new ItemStack(ExpansionContent.testTotem);
		check(context, DomainService.place(owner, pos, id, totem) == PlaceResult.INCOMPLETE, "No structure yet");
		context.setBlock(relative, Blocks.GOLD_BLOCK);
		context.setBlock(secondRelative, Blocks.GOLD_BLOCK);
		check(context, DomainService.place(owner, pos, id, new ItemStack(TidesContent.SEED_OF_LIFE))
				== PlaceResult.NOT_A_TOTEM, "Not a Totem");

		// Breaking the structure interrupts: the Totem falls out and nothing is established.
		check(context, DomainService.place(owner, pos, id, totem) == PlaceResult.SUCCESS && totem.isEmpty(),
				"Could not place");
		tick(context, DomainService.CHARGE_TICKS - 1);
		context.setBlock(relative, Blocks.AIR);
		tick(context, 2);
		check(context, DomainService.at(storage, level, pos).isEmpty(), "A broken structure kept charging");
		ItemEntity dropped = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3),
				item -> item.getItem().getItem() == ExpansionContent.testTotem).getFirst();
		totem = dropped.getItem().copy();
		dropped.discard();

		// Taking the Totem out cancels, and the time does not carry over.
		context.setBlock(relative, Blocks.GOLD_BLOCK);
		check(context, DomainService.place(owner, pos, id, totem) == PlaceResult.SUCCESS, "Could not place again");
		tick(context, DomainService.CHARGE_TICKS - 1);
		check(context, DomainService.retrieve(other, pos).isEmpty(), "Someone else took the Totem");
		totem = DomainService.retrieve(owner, pos);
		check(context, !totem.isEmpty() && DomainService.at(storage, level, pos).isEmpty(), "Charging not cancelled");
		DomainService.place(owner, pos, id, totem);
		tick(context, DomainService.CHARGE_TICKS - 1);
		check(context, !DomainService.at(storage, level, pos).orElseThrow().established(), "Established early");

		// A restart is an interruption: progress is not saved.
		var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
		var saved = DomainStorage.CODEC.encodeStart(ops, storage).getOrThrow();
		check(context, DomainStorage.CODEC.parse(ops, saved).isSuccess(), "Charging Domain did not load");

		tick(context, 1);
		var domain = DomainService.at(storage, level, pos).orElseThrow();
		check(context, domain.established(), "Not established after five minutes");
		var reloaded = DomainStorage.CODEC.parse(ops, DomainStorage.CODEC.encodeStart(ops, storage).getOrThrow())
				.getOrThrow();
		var copy = DomainService.at(reloaded, level, pos).orElseThrow();
		check(context, copy.established() && copy.totemId().equals(domain.totemId())
				&& copy.held().getItem() == ExpansionContent.testTotem, "Domain changed when saved and loaded");

		totem = DomainService.retrieve(owner, pos);
		check(context, DomainService.at(storage, level, pos).orElseThrow().established(), "Domain left with the Totem");
		check(context, DomainService.place(owner, second, id, totem.copy()) == PlaceResult.TOTEM_HAS_DOMAIN,
				"One Totem charged two Domains");
		check(context, DomainService.place(owner, pos, id, new ItemStack(TidesContent.MIRAGE_TOTEM))
				== PlaceResult.OCCUPIED, "Another Totem took over the structure");

		// Only the owning Totem benefits, within 64 blocks.
		EquipmentService.setTotem(owner, totem);
		EquipmentService.setTotem(other, new ItemStack(ExpansionContent.testTotem));
		check(context, DomainService.isInOwnDomain(owner), "Owner gets no Domain");
		check(context, !DomainService.isInOwnDomain(other), "Another Totem of the same kind benefits");
		double x = pos.getX() + 0.5;
		double y = pos.getY() + 0.5;
		double z = pos.getZ() + 0.5;
		owner.snapTo(x + 63.5, y, z);
		check(context, DomainService.isInOwnDomain(owner), "Inside the radius");
		owner.snapTo(x + 64.5, y, z);
		check(context, !DomainService.isInOwnDomain(owner), "Outside the radius");
		owner.snapTo(x, y + 1, z);

		TestPlayers.use(owner, new ItemStack(TidesContent.SEED_OF_LIFE));
		ExpansionContent.UTILITY.calls.clear();
		AbilityService.activate(owner, AbilitySlot.UTILITY);
		check(context, ExpansionContent.UTILITY.calls.getFirst().inDomain(), "Ability not told about the Domain");

		context.setBlock(relative, Blocks.AIR);
		tick(context, 1);
		check(context, !DomainService.isInOwnDomain(owner), "A broken structure still gives its Domain");
		context.setBlock(relative, Blocks.GOLD_BLOCK);
		tick(context, 1);
		check(context, DomainService.isInOwnDomain(owner), "A repaired structure did not return");

		storage.removeAt(level.dimension(), pos);
		TestPlayers.remove(context, owner, other);
		context.succeed();
	}

	private static void tick(GameTestHelper context, int ticks) {
		for (int i = 0; i < ticks; i++) {
			DomainService.tick(context.getLevel().getServer());
		}
	}

	private static void check(GameTestHelper context, boolean condition, String message) {
		context.assertTrue(condition, Component.literal(message));
	}
}
