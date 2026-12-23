package dev.nextech.mod.content.network;

import dev.nextech.api.energy.EnergyCableType;
import dev.nextech.core.network.cable.CableLayer;
import dev.nextech.core.network.cable.CablePos;
import dev.nextech.core.network.cable.CableRay;
import dev.nextech.core.network.cable.CableToolSelection;
import dev.nextech.core.network.cable.CableWorld;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.cable.CableService;
import dev.nextech.mod.cable.CableTypes;
import dev.nextech.mod.cable.LevelCableWorld;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.device.DeviceHostBlockEntity;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * The cable tool (H2, docs/NETWORK_SYSTEM.md §17.13). Works from the main hand only, on the selected
 * layer: use on a block lays a cell (before the block's own use, so a chest or lever is not
 * opened or pulled), sneak-use on a block removes one, sneak-use in air removes the cell the player
 * looks at or, if there is none, selects the next layer. A cable item in the off hand selects its
 * layer; otherwise the tool's {@code nextech:cable_layer} setting does, read on the server only.
 *
 * <p>Every main-hand outcome is a success or a failure, never a pass, so the client neither tries
 * the off-hand item nor falls through from using on a block to using in air; an off-hand use while
 * the tool is in the main hand fails outright.
 *
 * <p>Use on a device that takes this kind of cable picks it as the start of a route; the next use picks
 * the end and the cable finds its own way between them ({@link CableRoutes}). Sneak-use in air forgets
 * a picked start.
 */
public final class CableToolItem extends Item {
	/** A use this soon after the previous one is a held button repeating, which never changes the layer. */
	static final int REPEAT_TICKS = 5;

	private static final Map<UUID, CablePos> LAST_PLACED = new WeakHashMap<>();
	private static final Map<UUID, Long> LAST_USE = new WeakHashMap<>();

	public CableToolItem(Properties properties) {
		super(properties);
	}

	/** Registers the interaction hooks (once, from {@link NexTechContent#register()}). */
	public static void registerHooks() {
		UseBlockCallback.EVENT.register(CableToolItem::useBlock);
		UseItemCallback.EVENT.register((player, level, hand) -> guardsOffhand(player, hand) ? InteractionResult.FAIL : InteractionResult.PASS);
	}

	// ------------------------------------------------------------------ hooks

	/** Runs before the block's own use, on both sides (Fabric). */
	static InteractionResult useBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		if (player.isSpectator() || !player.getMainHandItem().is(NexTechContent.CABLE_TOOL)) {
			return InteractionResult.PASS;
		}
		if (hand != InteractionHand.MAIN_HAND) {
			return InteractionResult.FAIL; // the main hand already handled this click: never the off-hand item too
		}
		if (!(level instanceof ServerLevel server) || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.SUCCESS; // the client cannot see cable data: send the click, the server decides
		}
		return onBlock(serverPlayer, server, hit);
	}

	/** The tool is in the main hand and this is the off hand: the click belongs to the tool. */
	private static boolean guardsOffhand(Player player, InteractionHand hand) {
		return hand == InteractionHand.OFF_HAND && !player.isSpectator() && player.getMainHandItem().is(NexTechContent.CABLE_TOOL);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		// Reached only if the block hook did not handle the click (the tool in the off hand): nothing to do.
		return context.getHand() == InteractionHand.MAIN_HAND ? InteractionResult.FAIL : InteractionResult.PASS;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (hand != InteractionHand.MAIN_HAND) {
			return InteractionResult.PASS; // the tool does nothing from the off hand
		}
		if (!(level instanceof ServerLevel server) || !(player instanceof ServerPlayer serverPlayer)) {
			return InteractionResult.SUCCESS;
		}
		return onAir(serverPlayer, server);
	}

	@Override
	public Component getName(ItemStack stack) {
		CableLayer layer = CableToolSelection.resolve(null, stack.get(NexTechContent.CABLE_LAYER), CableTypes::byKey).layer();
		EnergyCableType addon = CableTypes.type(layer);
		return Component.translatable("item.nextech.cable_tool.layer", super.getName(stack), addon != null ? Component.literal(addon.name())
				: Component.translatable("nextech.cable_layer." + layer.key()));
	}

	// ------------------------------------------------------------------ server

	private static InteractionResult onBlock(ServerPlayer player, ServerLevel level, BlockHitResult hit) {
		boolean repeat = stamp(player, level);
		CableService service = service(level);
		BlockPos clicked = hit.getBlockPos();
		if (service == null) {
			return fail(player, "Cables are not available right now");
		}
		if (!player.mayBuild() || !level.mayInteract(player, clicked)) {
			return fail(player, "You cannot change cables here");
		}
		CableToolSelection selection = selection(player);
		CablePos at = pos(clicked);
		CablePos beside = pos(clicked.relative(hit.getDirection()));
		if (player.isShiftKeyDown()) {
			return remove(player, level, service, selection, List.of(at, beside), false, repeat);
		}
		CableLayer layer = selection.layer();
		if (CableRoutes.pending(player, layer) || CableRoutes.isPort(level, service, clicked, hit.getDirection(), layer)
				|| CableRoutes.cellAt(service, at, layer)) {
			if (repeat) {
				return InteractionResult.FAIL; // a held button picks no second end
			}
			CableRoutes.Outcome outcome = CableRoutes.click(player, level, service, clicked, hit.getDirection(), layer);
			if (!outcome.done()) {
				return fail(player, prefix(selection) + outcome.message());
			}
			level.playSound(null, clicked, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.6f, 1.4f);
			return done(player, prefix(selection) + outcome.message());
		}
		boolean device = level.getBlockEntity(clicked) instanceof DeviceHostBlockEntity;
		CablePos target = device || (layer.energy() ? service.energyCell(at) != null : service.world().cellAt(at) != CableWorld.NO_CELL) ? beside : at;
		if (!CableSupply.has(player, layer, 1)) {
			return fail(player, prefix(selection) + "You need a " + CableRoutes.name(layer) + " cable in your inventory");
		}
		CableService.Result result = layer.energy() ? service.placeEnergy(target, layer) : service.place(target, LAST_PLACED.get(player.getUUID()));
		if (!result.done()) {
			return fail(player, prefix(selection) + result.message());
		}
		if (!layer.energy()) {
			LAST_PLACED.put(player.getUUID(), target);
		}
		CableSupply.take(player, layer, 1);
		level.playSound(null, clicked, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.6f, 1.4f);
		return done(player, prefix(selection) + result.message());
	}

	private static InteractionResult onAir(ServerPlayer player, ServerLevel level) {
		boolean repeat = stamp(player, level);
		CableToolSelection selection = selection(player);
		if (!player.isShiftKeyDown()) {
			return done(player, prefix(selection) + "Cable tool: " + CableTypes.label(selection.layer()) + " layer" + from(selection)
					+ ". Sneak-use in air to change it");
		}
		if (CableRoutes.cancel(player)) {
			return done(player, "Stopped");
		}
		CableService service = service(level);
		if (service == null) {
			return fail(player, "Cables are not available right now");
		}
		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getViewVector(1.0f);
		List<CablePos> ray = CableRay.walk(eye.x, eye.y, eye.z, look.x, look.y, look.z, player.blockInteractionRange());
		for (CablePos p : ray) {
			int mask = service.world().cellAt(p, selection.layer());
			if (mask >= 0 || mask == CableWorld.UNKNOWN || selection.layer().energy() && leftover(service, p)) {
				return remove(player, level, service, selection, List.of(p), true, repeat);
			}
			CableLayer other = otherLayerAt(service.world(), p, selection.layer());
			if (other != null) {
				return fail(player, wrongLayer(selection, other));
			}
			BlockPos block = new BlockPos(p.x(), p.y(), p.z());
			if (!p.equals(ray.get(0)) && !level.getBlockState(block).getCollisionShape(level, block).isEmpty()) {
				return fail(player, "A block is in the way: sneak-use on the block to remove a cable inside it");
			}
		}
		return cycle(player, selection, repeat);
	}

	/**
	 * Removes the selected layer's cell at the first of the candidate positions that holds one.
	 *
	 * @param inAir whether the candidates come from a ray (a miss then selects the next layer)
	 */
	private static InteractionResult remove(ServerPlayer player, ServerLevel level, CableService service, CableToolSelection selection,
			List<CablePos> candidates, boolean inAir, boolean repeat) {
		LevelCableWorld world = service.world();
		CablePos target = null;
		boolean unknown = false;
		for (CablePos p : candidates) {
			int mask = world.cellAt(p, selection.layer());
			if (mask >= 0) {
				target = p;
				break;
			}
			unknown |= mask == CableWorld.UNKNOWN;
		}
		CableLayer layer = selection.layer();
		if (target == null && layer.energy()) {
			// a cable whose mod is not installed cannot be selected: any energy layer takes it out
			target = candidates.stream().filter(p -> leftover(service, p)).findFirst().orElse(null);
			layer = target == null ? layer : service.energyCell(target).layer();
		}
		if (target == null) {
			if (unknown) {
				return fail(player, "That position is not loaded or its cable data is damaged");
			}
			for (CablePos p : candidates) {
				CableLayer other = otherLayerAt(world, p, selection.layer());
				if (other != null) {
					return fail(player, wrongLayer(selection, other));
				}
			}
			return inAir ? cycle(player, selection, repeat) : fail(player, prefix(selection) + "No " + CableTypes.label(selection.layer()) + " cable here");
		}
		if (!player.mayBuild() || !level.mayInteract(player, new BlockPos(target.x(), target.y(), target.z()))) {
			return fail(player, "You cannot change cables here");
		}
		CableService.Result result = selection.layer().energy() ? service.removeEnergy(target) : service.remove(target);
		if (!result.done()) {
			return fail(player, prefix(selection) + result.message());
		}
		CableSupply.giveBack(player, layer);
		level.playSound(null, new BlockPos(target.x(), target.y(), target.z()), SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 0.6f, 1.4f);
		return done(player, prefix(selection) + result.message());
	}

	private static InteractionResult cycle(ServerPlayer player, CableToolSelection selection, boolean repeat) {
		if (repeat) {
			return InteractionResult.FAIL; // a held button: only a new click changes the layer
		}
		if (selection.source() == CableToolSelection.Source.OFFHAND) {
			return fail(player, "No cable found. The cable in your off hand selects the layer (" + CableTypes.label(selection.layer())
					+ "): change or empty the off hand to switch");
		}
		CableLayer next = selection.cycled(CableTypes.choices());
		player.getMainHandItem().set(NexTechContent.CABLE_LAYER, CableTypes.key(next));
		return done(player, "Cable tool: " + CableTypes.label(next) + " layer");
	}

	// ------------------------------------------------------------------ helpers

	/**
	 * The layer the tool works on for this player (server side: the client's copy of the setting is
	 * never asked).
	 *
	 * @param player the player holding the tool
	 * @return the selection
	 */
	public static CableToolSelection selection(Player player) {
		return CableToolSelection.resolve(CableSupply.layerOf(player.getOffhandItem()), player.getMainHandItem().get(NexTechContent.CABLE_LAYER),
				CableTypes::byKey);
	}

	/** Whether an energy cable lies here whose mod is not installed. */
	private static boolean leftover(CableService service, CablePos pos) {
		CableService.EnergyCell cell = service.energyCell(pos);
		return cell != null && !CableTypes.available(cell.layer());
	}

	private static CableLayer otherLayerAt(LevelCableWorld world, CablePos pos, CableLayer selected) {
		for (CableLayer layer : CableLayer.values()) {
			if (layer != selected && world.cellAt(pos, layer) >= 0) {
				return layer;
			}
		}
		return null;
	}

	private static String wrongLayer(CableToolSelection selection, CableLayer found) {
		return prefix(selection) + "That cable is on the " + CableTypes.label(found) + " layer; the tool is set to " + CableTypes.label(selection.layer())
				+ from(selection) + ". Nothing was removed";
	}

	private static String from(CableToolSelection selection) {
		return selection.source() == CableToolSelection.Source.OFFHAND ? " (by the off-hand cable)" : "";
	}

	private static String prefix(CableToolSelection selection) {
		return selection.unknown() == null ? "" : "Unknown layer setting \"" + abbreviate(selection.unknown()) + "\", using network. ";
	}

	private static String abbreviate(String value) {
		return value.length() <= CableToolSelection.MAX_KEY_LENGTH ? value : value.substring(0, CableToolSelection.MAX_KEY_LENGTH) + "...";
	}

	/** Records this use; returns whether it follows the previous one too closely to be a new click. */
	private static boolean stamp(ServerPlayer player, ServerLevel level) {
		long now = level.getGameTime();
		Long previous = LAST_USE.put(player.getUUID(), now);
		return previous != null && now - previous >= 0 && now - previous <= REPEAT_TICKS;
	}

	private static CableService service(ServerLevel level) {
		return NexTechRuntime.network().flatMap(n -> n.cables()).map(c -> c.service(level)).orElse(null);
	}

	private static InteractionResult done(ServerPlayer player, String message) {
		player.displayClientMessage(Component.literal(message), true);
		return InteractionResult.SUCCESS_SERVER;
	}

	private static InteractionResult fail(ServerPlayer player, String message) {
		player.displayClientMessage(Component.literal(message), true);
		return InteractionResult.FAIL;
	}

	private static CablePos pos(BlockPos p) {
		return new CablePos(p.getX(), p.getY(), p.getZ());
	}
}
