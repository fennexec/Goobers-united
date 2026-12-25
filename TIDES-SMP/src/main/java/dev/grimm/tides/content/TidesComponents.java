package dev.grimm.tides.content;

import dev.grimm.tides.TidesSMP;
import dev.grimm.tides.patron.SoulTimers;
import dev.grimm.tides.patron.TotemStage;
import net.minecraft.core.Registry;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;

import java.util.UUID;

public final class TidesComponents {

	public static final DataComponentType<TotemStage> TOTEM_STAGE = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE, TidesSMP.id("totem_stage"),
			DataComponentType.<TotemStage>builder()
					.persistent(TotemStage.CODEC)
					.networkSynchronized(TotemStage.STREAM_CODEC)
					.build());

	/** Identifies one particular Totem, so that a Domain can belong to it. Set when first needed. */
	public static final DataComponentType<UUID> TOTEM_ID = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE, TidesSMP.id("totem_id"),
			DataComponentType.<UUID>builder()
					.persistent(UUIDUtil.CODEC)
					.networkSynchronized(UUIDUtil.STREAM_CODEC)
					.build());

	/** The Stage IV cooldowns, kept on the Soul so that handing it on resets nothing. */
	public static final DataComponentType<SoulTimers> SOUL_TIMERS = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE, TidesSMP.id("soul_timers"),
			DataComponentType.<SoulTimers>builder()
					.persistent(SoulTimers.CODEC)
					.networkSynchronized(SoulTimers.STREAM_CODEC)
					.build());

	private TidesComponents() {}

	public static void init() {}
}
