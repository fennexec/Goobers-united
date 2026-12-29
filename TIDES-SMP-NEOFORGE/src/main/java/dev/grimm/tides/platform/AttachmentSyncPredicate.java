package dev.grimm.tides.platform;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.IAttachmentHolder;

import java.util.function.BiPredicate;

/** Who an attachment is synchronised to. */
public final class AttachmentSyncPredicate {

	private AttachmentSyncPredicate() {}

	/** Everyone who can see the holder, and the holder. */
	public static BiPredicate<IAttachmentHolder, ServerPlayer> all() {
		return (holder, to) -> true;
	}

	/** Only the player the data belongs to. */
	public static BiPredicate<IAttachmentHolder, ServerPlayer> targetOnly() {
		return (holder, to) -> holder == to;
	}
}
