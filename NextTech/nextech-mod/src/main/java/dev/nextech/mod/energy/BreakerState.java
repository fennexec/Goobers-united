package dev.nextech.mod.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;
import net.minecraft.util.StringRepresentable;

import java.util.Optional;

/**
 * Persistent trip state of a breaker, kept in the device state store keyed by device UUID.
 *
 * <p>Invalid combinations (for example "closed" with a trip reason, a negative load) fail to
 * decode. The store then keeps the raw entry and the breaker starts {@link #CLOSED}; this is
 * logged (docs/DATA_SYSTEM.md §7 recovery convention).
 *
 * <p>Schema 2 adds the owner's protection settings ({@code config}, absent: the server default) and
 * the automatic reset's progress, all optional, so schema 1 entries read unchanged. A {@code config}
 * that does not decode is ignored (the defaults apply, which protect); the trip state is kept.
 *
 * @param tripped       whether the breaker is open
 * @param reason        why it tripped ({@link Reason#NONE} when closed)
 * @param trippedAt     game time of the trip, {@code -1} when closed
 * @param load          the load in FE/t that caused an overload trip, {@code 0} otherwise
 * @param resetAt       game time of the next automatic reset attempt, {@code -1} for none (only for an
 *                      overload trip under automatic reset)
 * @param attempts      automatic attempts (resets and deferrals) in the current episode
 * @param lastAutoReset game time of the last automatic reset, {@code -1} for none
 * @param lockedOut     an overload trip that used up its attempts: it waits for a reset by hand
 * @param config        the owner's settings; empty: {@link BreakerConfig#serverDefault()}
 */
public record BreakerState(boolean tripped, Reason reason, long trippedAt, long load, long resetAt, int attempts, long lastAutoReset,
		boolean lockedOut, Optional<BreakerConfig> config) {
	/** A closed breaker. */
	public static final BreakerState CLOSED = new BreakerState(false, Reason.NONE, -1, 0);
	/**
	 * Ticks a breaker must stay closed after an automatic reset before its next overload trip starts a
	 * new episode (a fresh count of attempts); a trip sooner continues the episode (one minute).
	 */
	public static final long STABLE_TICKS = 1200;

	/**
	 * A trip state without settings or automatic reset progress (schema 1).
	 *
	 * @param tripped   whether it is open
	 * @param reason    why
	 * @param trippedAt when
	 * @param load      overload load
	 */
	public BreakerState(boolean tripped, Reason reason, long trippedAt, long load) {
		this(tripped, reason, trippedAt, load, -1, 0, -1, false, Optional.empty());
	}

	/** Requires a config holder. */
	public BreakerState {
		java.util.Objects.requireNonNull(config, "config");
	}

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

	/** Codec (schema version 2), with validation. */
	public static final Codec<BreakerState> CODEC = RecordCodecBuilder.<BreakerState>create(i -> i.group(
			Codec.BOOL.fieldOf("tripped").forGetter(BreakerState::tripped),
			Reason.CODEC.fieldOf("reason").forGetter(BreakerState::reason),
			Codec.LONG.fieldOf("tripped_at").forGetter(BreakerState::trippedAt),
			Codec.LONG.optionalFieldOf("load", 0L).forGetter(BreakerState::load),
			Codec.LONG.optionalFieldOf("reset_at", -1L).forGetter(BreakerState::resetAt),
			Codec.INT.optionalFieldOf("attempts", 0).forGetter(BreakerState::attempts),
			Codec.LONG.optionalFieldOf("last_auto_reset", -1L).forGetter(BreakerState::lastAutoReset),
			Codec.BOOL.optionalFieldOf("locked_out", false).forGetter(BreakerState::lockedOut),
			BreakerConfig.CODEC.lenientOptionalFieldOf("config").forGetter(BreakerState::config)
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
		boolean overload = s.tripped && s.reason == Reason.OVERLOAD;
		if (s.resetAt < -1 || (s.resetAt >= 0 && !overload) || (s.lockedOut && (!overload || s.resetAt >= 0))) {
			return DataResult.error(() -> "invalid automatic reset state: reset_at=" + s.resetAt + " locked_out=" + s.lockedOut);
		}
		if (s.attempts < 0 || s.attempts > BreakerConfig.MAX_RETRIES || s.lastAutoReset < -1) {
			return DataResult.error(() -> "invalid automatic reset progress: attempts=" + s.attempts + " last=" + s.lastAutoReset);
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

	/** @return the settings that apply: the owner's, or the server default */
	public BreakerConfig settings() {
		return config.orElseGet(BreakerConfig::serverDefault);
	}

	/** @return a copy with these settings (the trip and reset progress kept, a pending reset re-planned) */
	public BreakerState withConfig(BreakerConfig value, long now) {
		BreakerState s = new BreakerState(tripped, reason, trippedAt, load, resetAt, attempts, lastAutoReset, lockedOut, Optional.of(value));
		boolean overload = tripped && reason == Reason.OVERLOAD;
		if (!overload) {
			return s;
		}
		if (!value.autoReset()) {
			// manual now: nothing pending; it waits for a hand
			return new BreakerState(true, reason, trippedAt, load, -1, attempts, lastAutoReset, false, s.config);
		}
		if (resetAt < 0 && !lockedOut) {
			// automatic now, while tripped by an overload: the first attempt after a full delay from now
			return new BreakerState(true, reason, trippedAt, load, now + value.delay(), attempts, lastAutoReset, false, s.config);
		}
		if (lockedOut && attempts < value.retries()) {
			// a higher retry limit gives the locked-out breaker its remaining attempts, after a full delay
			return new BreakerState(true, reason, trippedAt, load, now + value.delay(), attempts, lastAutoReset, false, s.config);
		}
		return s;
	}

	/** @return tripped by hand (player, command, Devices app, automation): no automatic reset; settings kept */
	public BreakerState trippedByHand(long now) {
		return new BreakerState(true, Reason.MANUAL, now, 0, -1, 0, -1, false, config);
	}

	/** @return reset by hand (player, command, Devices app, automation): a new start, settings kept */
	public BreakerState resetByHand() {
		return new BreakerState(false, Reason.NONE, -1, 0, -1, 0, -1, false, config);
	}

	/**
	 * Tripped by an overload. Under automatic reset the first (or next) attempt is planned; a trip within
	 * {@link #STABLE_TICKS} of the last automatic reset continues that episode, and an episode that used up
	 * its attempts locks out.
	 *
	 * @param now  game time
	 * @param over the load, FE/t
	 * @return the state
	 */
	public BreakerState trippedByOverload(long now, long over) {
		BreakerConfig c = settings();
		int used = lastAutoReset >= 0 && now - lastAutoReset <= STABLE_TICKS ? attempts : 0;
		if (!c.autoReset()) {
			return new BreakerState(true, Reason.OVERLOAD, now, over, -1, used, lastAutoReset, false, config);
		}
		boolean lock = used >= c.retries();
		return new BreakerState(true, Reason.OVERLOAD, now, over, lock ? -1 : now + c.delay(), used, lastAutoReset, lock, config);
	}

	/**
	 * An automatic attempt found the overload still there: counted; the next attempt after the delay, or
	 * a lockout when the attempts are used up. Still tripped.
	 *
	 * @param now game time
	 * @return the state
	 */
	public BreakerState deferred(long now) {
		BreakerConfig c = settings();
		int used = attempts + 1;
		boolean lock = used >= c.retries();
		return new BreakerState(true, reason, trippedAt, load, lock ? -1 : now + c.delay(), used, lastAutoReset, lock, config);
	}

	/** @return closed by an automatic attempt (counted; the episode goes on for {@link #STABLE_TICKS}) */
	public BreakerState resetAutomatically(long now) {
		return new BreakerState(false, Reason.NONE, -1, 0, -1, Math.min(attempts + 1, BreakerConfig.MAX_RETRIES), now, false, config);
	}

	/** @return whether an automatic attempt is due now */
	public boolean attemptDue(long now) {
		return tripped && reason == Reason.OVERLOAD && resetAt >= 0 && now >= resetAt;
	}

	/**
	 * Creates the state spec for a breaker device type.
	 *
	 * @param deviceType the device type
	 * @return the spec (schema version 2)
	 */
	public static DeviceStateSpec<BreakerState> spec(NamespacedId deviceType) {
		// 2: settings and automatic reset progress, all optional: schema 1 data reads unchanged
		return new DeviceStateSpec<>(deviceType, CODEC, () -> CLOSED,
				MigrationChain.<Tag>builder(deviceType + "/breaker", 2)
						.add(new dev.nextech.core.data.Migration<>(1, "breaker settings and automatic reset progress (optional fields)", t -> t))
						.build());
	}
}
