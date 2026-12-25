package dev.malady.client.agility;

import com.mojang.blaze3d.platform.InputConstants;
import dev.malady.client.TreatingClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;

/** Only ahead is a walk, with Shift a jog, with Ctrl a sprint. Sneaking has moved to C for that, and saving a creative hotbar from there to V. */
public final class Keys {
	public static final KeyMapping JOG = new KeyMapping("key.malady.jog", InputConstants.KEY_LSHIFT, TreatingClient.CATEGORY);

	private Keys() {
	}

	static void register() {
		KeyBindingHelper.registerKeyBinding(JOG);
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> makeRoom(client.options));
	}

	/** Who has played before has the old keys saved. Whatever they chose themselves stays, unless it is the very same key. */
	public static void makeRoom(Options options) {
		boolean moved = give(options.keyShift, JOG);
		moved |= give(options.keySaveHotbarActivator, options.keyShift);
		if (moved) {
			KeyMapping.resetMapping();
			options.save();
		}
	}

	private static boolean give(KeyMapping key, KeyMapping other) {
		if (key.isUnbound() || !key.same(other) || key.isDefault()) {
			return false;
		}
		key.setKey(key.getDefaultKey());
		return true;
	}

	/** Whether the player asks to be faster than a walk. */
	static boolean faster(LocalPlayer player) {
		return JOG.isDown() || player.input.keyPresses.sprint();
	}

	/** Where nobody jogs, the key still does what it always did: goes down when flying or swimming, holds on to a ladder, gets off a horse. */
	public static boolean sneaks() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && JOG.isDown() && (player.getAbilities().flying || player.isPassenger() || !player.onGround() && (player.isInWater() || player.isInLava() || player.onClimbable()));
	}

	/** Whether the key makes one start to run. */
	public static boolean jogs() {
		return JOG.isDown() && !sneaks();
	}

	/** Whether a run ends because its key was let go. In the air and in water it is as in Minecraft. */
	public static boolean slowsDown(LocalPlayer player) {
		return !faster(player) && !player.getAbilities().flying && !player.isInWater() && !player.isPassenger() && !player.isFallFlying();
	}
}
