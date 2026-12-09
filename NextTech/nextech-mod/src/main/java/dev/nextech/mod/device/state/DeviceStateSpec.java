package dev.nextech.mod.device.state;

import com.mojang.serialization.Codec;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.data.MigrationChain;
import net.minecraft.nbt.Tag;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Describes the persistent state of one device type: its codec, current schema version,
 * default value and migrations. State objects should be immutable records.
 *
 * @param deviceType the device type this state belongs to
 * @param codec      the codec for the current version
 * @param defaults   creates the state of a new device
 * @param migrations upgrades older stored versions; its current version is the version written
 * @param <S>        the state type
 */
public record DeviceStateSpec<S>(NamespacedId deviceType, Codec<S> codec, Supplier<S> defaults, MigrationChain<Tag> migrations) {
	/**
	 * Validates the spec.
	 *
	 * @throws NullPointerException if any component is null
	 */
	public DeviceStateSpec {
		Objects.requireNonNull(deviceType, "deviceType");
		Objects.requireNonNull(codec, "codec");
		Objects.requireNonNull(defaults, "defaults");
		Objects.requireNonNull(migrations, "migrations");
	}

	/**
	 * Returns the schema version written for this state.
	 *
	 * @return the version
	 */
	public int version() {
		return migrations.currentVersion();
	}
}
