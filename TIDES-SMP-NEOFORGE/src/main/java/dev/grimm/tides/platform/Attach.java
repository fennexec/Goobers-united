package dev.grimm.tides.platform;

import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import org.jetbrains.annotations.Nullable;

/** Reads and writes data attachments, treating "never set" as absent. Synced types sync on every write. */
public final class Attach {

	private Attach() {}

	public static <T> T get(IAttachmentHolder holder, AttachmentType<T> type, T fallback) {
		return holder.hasData(type) ? holder.getData(type) : fallback;
	}

	public static <T> @Nullable T get(IAttachmentHolder holder, AttachmentType<T> type) {
		return holder.hasData(type) ? holder.getData(type) : null;
	}

	/** Setting null removes the attachment. */
	public static <T> void set(IAttachmentHolder holder, AttachmentType<T> type, @Nullable T value) {
		if (value == null) {
			holder.removeData(type);
		} else {
			holder.setData(type, value);
		}
	}

	/** Returns what was there, or null. */
	public static <T> @Nullable T remove(IAttachmentHolder holder, AttachmentType<T> type) {
		return holder.removeData(type);
	}

	public static boolean has(IAttachmentHolder holder, AttachmentType<?> type) {
		return holder.hasData(type);
	}
}
