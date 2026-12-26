package dev.bellum.gun;

import dev.bellum.Bellum;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Who looks through their sights. Only for others to see. */
public final class Aiming {
	private static final AttachmentType<Boolean> AIMS = AttachmentRegistry.create(Bellum.id("aims"), builder -> builder.syncWith(ByteBufCodecs.BOOL, AttachmentSyncPredicate.allButTarget()));

	private Aiming() {
	}

	public static void register() {
	}

	public static void set(ServerPlayer player, boolean aims) {
		if (aims != aims(player)) {
			player.setAttached(AIMS, aims);
		}
	}

	public static boolean aims(Player player) {
		return player.getAttachedOrElse(AIMS, false) && player.getMainHandItem().getItem() instanceof GunItem;
	}
}
