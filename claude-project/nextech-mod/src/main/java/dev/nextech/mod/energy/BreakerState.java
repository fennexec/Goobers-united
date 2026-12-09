package dev.nextech.mod.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;
import net.minecraft.util.StringRepresentable;

/**
 * Persistent trip state of a breaker, kept in the device state store keyed by device UUID.
 *
 * <p>Invalid combinations (for example "closed" with a trip reason, a negative load) fail to
 * decode. The store then keeps the raw entry and the breaker starts {@link #CLOSED}; this is
 * logged (docs/DATA_SYSTEM.md §7 recovery convention).
 *
 * @param tripped   whether the breaker is open
 * @param reason    why it tripped ({@link Reason#NONE} when closed)
 * @param trippedAt game time of the trip, {@code -1} when closed
 * @param load      the load in FE/t that caused an overload trip, {@code 0} otherwise
 */
public record BreakerState(boolean tripped, Reason reason, long trippedAt, long load) {
	/** A closed breaker. */
	public static final BreakerState CLOSED = new BreakerState(false, Reason.NONE, -1, 0);

	/** Why a breaker is open. */
	public enum Reason implements StringRepresentable {
		/** Not tripped. */
		NONE("none"),
		/** Sustained overload detected by the energy engine. */
		OVERLOAD("overload"),
		/** Tripped by a player or a command. */
		MANUAL("manual");

		/** Codec by name. */
		public static final Codec<Reason> CODEC = StringRepresentable.fromEnum(Reason::values);
		private final String name;

		Reason(String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return name;
		}
	}

	/** Codec (schema version 1), with validation. */
	public static final Codec<BreakerState> CODEC = RecordCodecBuilder.<BreakerState>create(i -> i.group(
			Codec.BOOL.fieldOf("tripped").forGetter(BreakerState::tripped),
			Reason.CODEC.fieldOf("reason").forGetter(BreakerState::reason),
			Codec.LONG.fieldOf("tripped_at").forGetter(BreakerState::trippedAt),
			Codec.LONG.optionalFieldOf("load", 0L).forGetter(BreakerState::load)
	).apply(i, BreakerState::new)).validate(BreakerState::validate);

	private static DataResult<BreakerState> validate(BreakerState s) {
		if (s.tripped == (s.reason == Reason.NONE)) {
			return DataResult.error(() -> "inconsistent breaker state: tripped=" + s.tripped + " reason=" + s.reason.name);
		}
		if (s.tripped ? s.trippedAt < 0 : s.trippedAt != -1) {
			return DataResult.error(() -> "invalid trip time: " + s.trippedAt);
		}
		if (s.load < 0 || (s.reason != Reason.OVERLOAD && s.load != 0)) {
			return DataResult.error(() -> "invalid trip load: " + s.load);
		}
		return DataResult.success(s);
	}

	/**
	 * A breaker tripped by overload.
	 *
	 * @param gameTime when
	 * @param load     the load that caused it, FE/t
	 * @return the state
	 */
	public static BreakerState overload(long gameTime, long load) {
		return new BreakerState(true, Reason.OVERLOAD, gameTime, load);
	}

	/**
	 * A breaker tripped by hand.
	 *
	 * @param gameTime when
	 * @return the state
	 */
	public static BreakerState manual(long gameTime) {
		return new BreakerState(true, Reason.MANUAL, gameTime, 0);
	}

	/**
	 * Whether an automatic reset is due. Deterministic: it depends only on game time. Only
	 * {@link Reason#OVERLOAD} trips reset automatically; manual trips need a manual reset.
	 *
	 * @param gameTime         the current game time
	 * @param autoResetTicks   configured delay, {@code 0} = automatic reset disabled
	 * @return {@code true} if the breaker should close now
	 */
	public boolean autoResetDue(long gameTime, int autoResetTicks) {
		return autoResetTicks > 0 && tripped && reason == Reason.OVERLOAD && gameTime - trippedAt >= autoResetTicks;
	}

	/**
	 * Creates the state spec for a breaker device type.
	 *
	 * @param deviceType the device type
	 * @return the spec (schema version 1)
	 */
	public static DeviceStateSpec<BreakerState> spec(NamespacedId deviceType) {
		return new DeviceStateSpec<>(deviceType, CODEC, () -> CLOSED,
				MigrationChain.<Tag>builder(deviceType + "/breaker", 1).build());
	}
}
