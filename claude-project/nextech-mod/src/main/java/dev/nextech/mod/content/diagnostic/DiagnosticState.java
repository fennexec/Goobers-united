package dev.nextech.mod.content.diagnostic;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.content.NexTechBuiltinPlugin;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

/**
 * Persistent state of the diagnostic device: a server-authoritative counter of inspections and
 * the game time of the last one. Stored in the world-level device state store, not in the block entity.
 *
 * @param inspections     how many times players inspected the device
 * @param lastInspectedAt game time of the last inspection, or -1
 */
public record DiagnosticState(int inspections, long lastInspectedAt) {
	/** Codec (schema version 1). */
	public static final Codec<DiagnosticState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.INT.fieldOf("inspections").forGetter(DiagnosticState::inspections),
			Codec.LONG.fieldOf("last_inspected_at").forGetter(DiagnosticState::lastInspectedAt)
	).apply(i, DiagnosticState::new));

	/** State spec registered for the diagnostic device type. */
	public static final DeviceStateSpec<DiagnosticState> SPEC = new DeviceStateSpec<>(
			NexTechBuiltinPlugin.DIAGNOSTIC_DEVICE.id(), CODEC, () -> new DiagnosticState(0, -1),
			MigrationChain.<Tag>builder("diagnostic_device_state", 1).build());

	/**
	 * Returns the state after one more inspection.
	 *
	 * @param gameTime the current game time
	 * @return the new state
	 */
	public DiagnosticState inspected(long gameTime) {
		return new DiagnosticState(inspections + 1, gameTime);
	}
}
