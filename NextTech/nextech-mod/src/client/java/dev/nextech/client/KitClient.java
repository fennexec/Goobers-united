package dev.nextech.client;

import dev.nextech.mod.api.machine.BuildPlan;
import dev.nextech.mod.api.machine.MachineKit;
import dev.nextech.mod.api.machine.MachineKitBlockEntity;
import dev.nextech.mod.api.machine.MachineSize;
import dev.nextech.mod.content.kit.KitContent;
import dev.nextech.mod.content.kit.MachineKitMenu;
import dev.nextech.mod.content.workbench.WorkbenchContent;
import dev.nextech.mod.content.workbench.WorkbenchMenu;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.SpecialGuiElementRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** What the client shows of the machine kit: models, moving parts, smoke, sounds, tooltips. */
public final class KitClient {
	/** How far smoke and the like are shown, blocks. */
	private static final double EFFECTS = 48;
	/** How far machines are heard, and how many at once: more would only take sounds from the rest of the game. */
	private static final double HEARD = 16;
	private static final int VOICES = 4;

	private record Voice(MachineKitBlockEntity machine, double distance) {
	}

	private static final List<Voice> NEAR = new ArrayList<>();

	private KitClient() {
	}

	static void register() {
		KitModels.register();
		MachineKit.all().forEach(kit -> BlockEntityRenderers.register(kit.blockEntityType(), KitRenderer::new));
		MenuScreens.register(KitContent.MENU, KitScreen::new);
		BlockEntityRenderers.register(WorkbenchContent.WORKBENCH.blockEntityType(), WorkbenchRenderer::new); // in place of the one above
		MenuScreens.register(WorkbenchContent.MENU, WorkbenchScreen::new);
		ClientPlayNetworking.registerGlobalReceiver(WorkbenchMenu.Payload.TYPE, (payload, context) -> {
			if (context.player().containerMenu instanceof WorkbenchMenu menu && menu.containerId == payload.menu()) {
				menu.show(payload.view());
			}
		});
		ClientPlayNetworking.registerGlobalReceiver(MachineKitMenu.Payload.TYPE, (payload, context) -> {
			if (context.player().containerMenu instanceof MachineKitMenu menu && menu.containerId == payload.menu()) {
				menu.show(payload.view());
			}
		});
		SpecialGuiElementRegistry.register(context -> new GuideView(context.vertexConsumers()));
		ClientTickEvents.END_CLIENT_TICK.register(GuideHint::tick);
		ClientTickEvents.END_CLIENT_TICK.register(KitSite::tick);
		HandWork.register();
		BuildHud.register();
		ClientTickEvents.END_CLIENT_TICK.register(HandWork::tick);
		ClientTickEvents.END_CLIENT_TICK.register(BuildHud::tick);
		KitContent.clientMenu = frame -> {
			Minecraft client = Minecraft.getInstance();
			if (client.level != null && client.player != null && client.player.isShiftKeyDown() && GuideScreen.last() != null) {
				ClientPlayNetworking.send(new dev.nextech.mod.content.kit.Assembly.Choice(frame, GuideScreen.last()));
			} else if (client.level != null) {
				client.setScreen(new BuildMenuScreen(Guide.all(client.level), null, frame));
			}
		};
		KitContent.clientTick = KitClient::tick;
		KitContent.clientLook = KitClient::redraw;
		ClientTickEvents.END_CLIENT_TICK.register(KitClient::sounds);
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			tooltip(stack, lines);
			GuideHint.tooltip(stack, lines);
		});
	}

	/** Has all chunk sections a machine is in built anew. */
	private static void redraw(MachineKitBlockEntity machine) {
		if (machine.getLevel() instanceof ClientLevel) {
			machine.kit().size().cells().stream().map(c -> SectionPos.of(MachineSize.place(machine.getBlockPos(), machine.facing(), c))).distinct()
					.forEach(s -> Minecraft.getInstance().levelRenderer.setSectionDirty(s.x(), s.y(), s.z()));
		}
	}

	// ------------------------------------------------------------------ running machines

	private static void tick(MachineKitBlockEntity machine) {
		machine.arrive();
		WorkbenchRenderer.tick(machine);
		int speed = machine.shownSpeed();
		LocalPlayer player = Minecraft.getInstance().player;
		if (speed == 0 || player == null || machine.getLevel() == null) {
			return;
		}
		double distance = player.distanceToSqr(Vec3.atCenterOf(machine.getBlockPos()));
		if (distance > EFFECTS * EFFECTS) {
			return;
		}
		if (distance < HEARD * HEARD && machine.plan().running().isPresent()) {
			NEAR.add(new Voice(machine, distance));
		}
		long time = machine.getLevel().getGameTime() + (machine.getBlockPos().asLong() & 63); // not all in step
		for (BuildPlan.Step step : machine.plan().steps()) {
			machine.part(step.id()).ifPresent(part -> {
				for (BuildPlan.Effect effect : part.effects()) {
					if (time % slowed(effect.every(), speed) == 0) {
						Vec3 at = world(effect.at().scale(1 / 16.0), machine.facing()).add(Vec3.atLowerCornerOf(machine.getBlockPos()));
						Vec3 way = turned(effect.speed(), machine.facing());
						machine.getLevel().addParticle(effect.particle(), at.x, at.y, at.z, way.x, way.y, way.z);
					}
				}
			});
		}
	}

	private static int slowed(int every, int speed) {
		return Math.max(1, every * 100 / speed);
	}

	/** A place in the machine, seen from its control block's corner in the world. */
	private static Vec3 world(Vec3 at, Direction facing) {
		return turned(at.subtract(0.5, 0, 0.5), facing).add(0.5, 0, 0.5);
	}

	/** Where a place of a machine, in its pixels, is in the world. */
	static Vec3 world(MachineKitBlockEntity machine, Vec3 pixels) {
		return world(pixels.scale(1 / 16.0), machine.facing()).add(Vec3.atLowerCornerOf(machine.getBlockPos()));
	}

	/** Where a place in the world is in a machine, in its pixels. */
	static Vec3 inside(MachineKitBlockEntity machine, Vec3 at) {
		Vec3 v = at.subtract(Vec3.atLowerCornerOf(machine.getBlockPos())).subtract(0.5, 0, 0.5);
		Direction facing = machine.facing();
		return turned(v, facing.getAxis() == Direction.Axis.X ? facing.getOpposite() : facing).add(0.5, 0, 0.5).scale(16);
	}

	private static Vec3 turned(Vec3 v, Direction facing) {
		return switch (facing) {
			case EAST -> new Vec3(-v.z, v.y, v.x);
			case SOUTH -> new Vec3(-v.x, v.y, -v.z);
			case WEST -> new Vec3(v.z, v.y, -v.x);
			default -> v;
		};
	}

	/** The nearest running machines are heard. */
	private static void sounds(Minecraft client) {
		if (NEAR.isEmpty()) {
			return;
		}
		NEAR.sort(Comparator.comparingDouble(Voice::distance));
		for (Voice voice : NEAR.subList(0, Math.min(VOICES, NEAR.size()))) {
			MachineKitBlockEntity machine = voice.machine();
			BuildPlan.Sound sound = machine.plan().running().orElse(null);
			if (sound != null && client.level != null && client.level == machine.getLevel()
					&& client.level.getGameTime() % slowed(sound.every(), machine.shownSpeed()) == 0) {
				BlockPos at = machine.getBlockPos();
				client.level.playLocalSound(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, sound.sound(), SoundSource.BLOCKS, sound.volume(),
						sound.pitch() * (0.7f + 0.3f * machine.shownSpeed() / 100), false);
			}
		}
		NEAR.clear();
	}

	// ------------------------------------------------------------------ tooltips

	/** Says of a material which machines it is for, and of a better part what it is good for. */
	private static void tooltip(ItemStack stack, List<Component> lines) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null || stack.isEmpty() || BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("minecraft")) {
			return;
		}
		level.registryAccess().lookup(BuildPlan.KEY).ifPresent(plans -> plans.entrySet().forEach(entry -> {
			Component machine = Component.translatable(entry.getKey().location().toLanguageKey("block"));
			for (BuildPlan.Step step : entry.getValue().steps()) {
				step.better(stack).ifPresent(part -> {
					lines.add(Component.empty().append(part.name()).append(" for: ").append(machine).withStyle(ChatFormatting.GRAY));
					part.stats().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(stat -> lines.add(Component.literal(" ").append(
							Component.translatable("machine_stat." + stat.getKey(), String.format(Locale.ROOT, "%,d", stat.getValue()))).withStyle(ChatFormatting.DARK_AQUA)));
				});
			}
		}));
	}
}
