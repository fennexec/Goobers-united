package dev.grimm.tides.platform;

import com.mojang.serialization.Codec;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Creates NeoForge data attachments in the builder style the game code uses. Read and write them
 * with {@link Attach}: an attachment that was never set is absent, not a default value.
 */
public final class AttachmentRegistry {

	private AttachmentRegistry() {}

	public static <T> AttachmentType<T> create(ResourceLocation id, Consumer<Builder<T>> init) {
		Builder<T> builder = new Builder<>();
		init.accept(builder);
		AttachmentType.Builder<T> neo = AttachmentType.builder(() -> {
			throw new IllegalStateException("Read attachment " + id + " with Attach.get, which handles absence");
		});
		if (builder.codec != null) {
			neo.serialize(builder.codec);
			if (builder.copyOnDeath) {
				neo.copyOnDeath();
			}
		}
		if (builder.syncCodec != null) {
			neo.sync(builder.syncTo, builder.syncCodec);
		}
		AttachmentType<T> type = neo.build();
		Reg.queue(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, id, type);
		return type;
	}

	public static final class Builder<T> {
		private Codec<T> codec;
		private boolean copyOnDeath;
		private StreamCodec<? super RegistryFriendlyByteBuf, T> syncCodec;
		private BiPredicate<IAttachmentHolder, ServerPlayer> syncTo;

		/** Saved with the holder. */
		public Builder<T> persistent(Codec<T> codec) {
			this.codec = codec;
			return this;
		}

		/** Kept when a player dies and respawns. Needs {@link #persistent}. */
		public Builder<T> copyOnDeath() {
			this.copyOnDeath = true;
			return this;
		}

		/** Sent to the players {@code to} accepts whenever it changes. */
		public Builder<T> syncWith(StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
				BiPredicate<IAttachmentHolder, ServerPlayer> to) {
			this.syncCodec = codec;
			this.syncTo = to;
			return this;
		}
	}
}
