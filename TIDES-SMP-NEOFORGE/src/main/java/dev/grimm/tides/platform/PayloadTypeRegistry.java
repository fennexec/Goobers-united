package dev.grimm.tides.platform;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/** Declares the mod's packets; they are handed to NeoForge in RegisterPayloadHandlersEvent. */
public final class PayloadTypeRegistry {

	record Declared<T extends CustomPacketPayload>(CustomPacketPayload.Type<T> type,
			StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {}

	static final List<Declared<?>> TO_SERVER = new ArrayList<>();
	static final List<Declared<?>> TO_CLIENT = new ArrayList<>();

	private static final Registrar SERVERBOUND = new Registrar(TO_SERVER);
	private static final Registrar CLIENTBOUND = new Registrar(TO_CLIENT);

	private PayloadTypeRegistry() {}

	/** The IDs of every packet the mod declared, both ways. */
	public static java.util.Set<net.minecraft.resources.ResourceLocation> ids() {
		java.util.Set<net.minecraft.resources.ResourceLocation> ids = new java.util.HashSet<>();
		TO_SERVER.forEach(declared -> ids.add(declared.type().id()));
		TO_CLIENT.forEach(declared -> ids.add(declared.type().id()));
		return ids;
	}

	public static Registrar serverboundPlay() {
		return SERVERBOUND;
	}

	public static Registrar clientboundPlay() {
		return CLIENTBOUND;
	}

	public static final class Registrar {
		private final List<Declared<?>> into;

		private Registrar(List<Declared<?>> into) {
			this.into = into;
		}

		public <T extends CustomPacketPayload> void register(CustomPacketPayload.Type<T> type,
				StreamCodec<? super RegistryFriendlyByteBuf, T> codec) {
			into.add(new Declared<>(type, codec));
		}
	}
}
