package dev.grimm.tides.client;

import dev.grimm.tides.equipment.EquipmentService;
import dev.grimm.tides.equipment.TidesEquipment;
import dev.grimm.tides.patron.TotemItem;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Temporary multiplayer test driver: runs commands appended to drive.txt. Never committed. */
public final class Driver {
	private static int done;
	private static int wait;

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(Driver::tick);
	}

	private static net.minecraft.core.BlockPos mining;
	private static net.minecraft.client.KeyMapping held;
	private static int heldTicks;

	private static net.minecraft.client.KeyMapping mapping(Minecraft client, String name) {
		return java.util.Arrays.stream(client.options.keyMappings).filter(k -> k.getName().equals(name)).findFirst().orElseThrow();
	}

	private static void tick(Minecraft client) {
		if (held != null) {
			held.setDown(heldTicks-- > 0);
			if (heldTicks < 0) {
				held = null;
			}
		}
		if (mining != null && client.level != null) {
			if (client.level.getBlockState(mining).isAir()) {
				mining = null;
				client.gameMode.stopDestroyBlock();
			} else {
				client.gameMode.continueDestroyBlock(mining, net.minecraft.core.Direction.NORTH);
			}
		}
		if (wait-- > 0) {
			return;
		}
		try {
			Path file = client.gameDirectory.toPath().resolve("drive.txt");
			if (!Files.exists(file)) {
				return;
			}
			List<String> lines = Files.readAllLines(file);
			if (done >= lines.size()) {
				return;
			}
			if (client.player == null || client.level == null) {
				if (lines.get(done).equals("connect")) {
					done++;
					net.minecraft.client.gui.screens.ConnectScreen.startConnecting(new net.minecraft.client.gui.screens.TitleScreen(), client,
							net.minecraft.client.multiplayer.resolver.ServerAddress.parseString("localhost:25599"),
							new net.minecraft.client.multiplayer.ServerData("t", "localhost:25599", net.minecraft.client.multiplayer.ServerData.Type.OTHER), false, null);
					wait = 10;
				}
				return;
			}
			wait = 2;
			run(client, lines.get(done++));
		} catch (Exception e) {
			System.out.println("DRIVER ERROR " + e);
		}
	}

	private static Player find(Minecraft client, String name) {
		return client.level.players().stream().filter(p -> p.getScoreboardName().equals(name)).findFirst().orElse(null);
	}

	private static void run(Minecraft client, String line) {
		System.out.println("DRIVER RUN " + line);
		String[] p = line.split(" ", 2);
		String[] a = p.length > 1 ? p[1].split(" ") : new String[0];
		switch (p[0]) {
			case "key" -> net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.getKey(mapping(client, a[0]).saveString()));
			case "hold" -> {
				held = mapping(client, a[0]);
				heldTicks = Integer.parseInt(a[1]);
			}
			case "look" -> {
				client.player.setYRot(Float.parseFloat(a[0]));
				client.player.setYHeadRot(Float.parseFloat(a[0]));
				client.player.setXRot(Float.parseFloat(a[1]));
			}
			case "useon" -> {
				var pos = new net.minecraft.core.BlockPos(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]));
				System.out.println("DRIVER USEON " + client.gameMode.useItemOn(client.player, net.minecraft.world.InteractionHand.MAIN_HAND,
						new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
								net.minecraft.core.Direction.valueOf(a[3]), pos, false)));
			}
			case "mine" -> {
				mining = new net.minecraft.core.BlockPos(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]));
				client.gameMode.startDestroyBlock(mining, net.minecraft.core.Direction.NORTH);
			}
			case "block" -> System.out.println("DRIVER BLOCK " + client.level.getBlockState(
					new net.minecraft.core.BlockPos(Integer.parseInt(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]))));
			case "slot" -> client.player.getInventory().setSelectedSlot(Integer.parseInt(a[0]));
			case "info" -> {
				var me = client.player;
				System.out.println("DRIVER INFO pos=" + String.format("%.2f %.2f %.2f", me.getX(), me.getY(), me.getZ())
						+ " vy=" + String.format("%.2f", me.getDeltaMovement().y)
						+ " hp=" + me.getHealth() + "/" + me.getMaxHealth()
						+ " windows=" + dev.grimm.tides.ability.AbilityState.windows(me)
						+ " seized=" + me.getAttached(dev.grimm.tides.ability.AbilityState.SEIZED)
						+ " steps=" + me.getAttached(dev.grimm.tides.ability.AbilityState.STEPS)
						+ " cooldowns=" + me.getAttachedOrElse(dev.grimm.tides.equipment.TidesAttachments.COOLDOWNS, java.util.Map.of())
						+ " now=" + client.level.getGameTime()
						+ " effects=" + me.getActiveEffects().stream().map(e -> e.getEffect().getRegisteredName()).toList()
						+ " glowing=" + java.util.stream.StreamSupport.stream(client.level.entitiesForRendering().spliterator(), false)
								.filter(client::shouldEntityAppearGlowing).map(e -> e.getScoreboardName()).toList()
						+ " screen=" + (client.gui.screen() == null ? "none" : client.gui.screen().getClass().getSimpleName()));
			}
			case "cmd" -> client.player.connection.sendCommand(p[1]);
			case "state" -> client.level.players().forEach(other -> {
				TidesEquipment e = EquipmentService.equipment(other);
				System.out.println("DRIVER STATE " + other.getScoreboardName() + " totem=" + e.totem().getItem()
						+ " stage=" + TotemItem.stageOf(e.totem()) + " soul=" + !e.soul().isEmpty()
						+ " avatar=" + e.avatar() + " health=" + other.getHealth());
			});
			case "click" -> client.gameMode.handleContainerInput(client.player.containerMenu.containerId,
					Integer.parseInt(a[0]), a.length > 2 ? Integer.parseInt(a[2]) : 0, ContainerInput.valueOf(a[1]), client.player);
			case "menu" -> System.out.println("DRIVER MENU " + client.player.containerMenu.getClass().getSimpleName()
					+ " slot0=" + client.player.containerMenu.getSlot(0).getItem().getItem()
					+ " seedSlot=" + client.player.containerMenu.getSlot(2).getItem().getItem() + " heartSlot=" + client.player.containerMenu.getSlot(3).getItem().getItem()
					+ " inventory=" + client.player.getInventory().getNonEquipmentItems().stream().filter(i -> !i.isEmpty()).map(i -> i.getCount() + "x" + i.getItem()).toList());
			case "close" -> client.player.closeContainer();
			case "attack" -> {
				Player target = find(client, a[0]);
				if (target != null) {
					client.gameMode.attack(client.player, target);
				}
			}
			case "face" -> {
				Player target = find(client, a[0]);
				if (target != null) {
					client.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
							target.getEyePosition());
				}
			}
			case "camera" -> client.options.setCameraType(CameraType.valueOf(a[0]));
			case "shot" -> Screenshot.grab(client.gameDirectory, a[0] + ".png", client.gameRenderer.mainRenderTarget(), 1, m -> {});
			case "use" -> client.gameMode.useItem(client.player, net.minecraft.world.InteractionHand.MAIN_HAND);
			case "respawn" -> client.player.respawn();
			case "reload" -> client.reloadResourcePacks();
			case "fx" -> System.out.println("DRIVER FX active=" + dev.grimm.tides.client.vfx.VfxManager.active());
			case "fps" -> System.out.println("DRIVER FPS " + client.getFps() + " effects=" + dev.grimm.tides.client.vfx.VfxManager.active());
			case "hp" -> System.out.println("DRIVER HP hearts=" + client.player.getMaxHealth() / 2 + " health=" + client.player.getHealth());
			case "wait" -> wait = Integer.parseInt(a[0]);
			default -> System.out.println("DRIVER UNKNOWN " + line);
		}
	}
}
