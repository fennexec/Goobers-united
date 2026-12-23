package dev.nextech.mod.automation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.device.DeviceId;
import dev.nextech.mod.content.network.TerminalBlock;
import dev.nextech.mod.content.network.TerminalState;
import net.minecraft.core.UUIDUtil;

import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;

/**
 * A delayed automation action waiting for its tick: the automation fired at {@code firedAt} and its
 * action runs at {@code due} (absolute game time, saved with the world, so a restart neither resets
 * nor repeats the wait). It keeps what the action was when it fired; when due it runs only if the
 * automation still exists, is enabled and still has exactly that target and action (editing,
 * disabling or deleting an automation removes its pending actions anyway). No player or session
 * data: the owner only counts towards the per-owner limit.
 *
 * @param seq        its number (unique, increasing): the order of actions due on the same tick
 * @param automation the automation
 * @param owner      the automation's owner when it fired
 * @param firedAt    game time its trigger fired
 * @param due        game time its action runs
 * @param target     the target device then
 * @param action     the action then (empty: the redstone pulse)
 * @param channel    PULSE: the channel then
 * @param pulse      PULSE: the pulse length then
 */
public record PendingAction(long seq, UUID automation, UUID owner, long firedAt, long due, DeviceId target, Optional<Automation.Action> action,
		int channel, int pulse) {
	/** Order of execution: due tick, then number. */
	public static final Comparator<PendingAction> ORDER = Comparator.comparingLong(PendingAction::due).thenComparingLong(PendingAction::seq);

	/** Codec, validated (an invalid entry does not decode: it is quarantined and never runs). */
	public static final Codec<PendingAction> CODEC = RecordCodecBuilder.<PendingAction>create(i -> i.group(
			Codec.LONG.fieldOf("seq").forGetter(PendingAction::seq),
			UUIDUtil.STRING_CODEC.fieldOf("automation").forGetter(PendingAction::automation),
			UUIDUtil.STRING_CODEC.fieldOf("owner").forGetter(PendingAction::owner),
			Codec.LONG.fieldOf("fired_at").forGetter(PendingAction::firedAt),
			Codec.LONG.fieldOf("due").forGetter(PendingAction::due),
			UUIDUtil.STRING_CODEC.xmap(DeviceId::new, DeviceId::uuid).fieldOf("target").forGetter(PendingAction::target),
			Automation.Action.CODEC.optionalFieldOf("action").forGetter(PendingAction::action),
			Codec.INT.fieldOf("channel").forGetter(PendingAction::channel),
			Codec.INT.fieldOf("pulse").forGetter(PendingAction::pulse)
	).apply(i, PendingAction::new)).validate(p -> p.problem() == null ? DataResult.success(p) : DataResult.error(p::problem));

	/** @return what is wrong, or null */
	public String problem() {
		if (seq < 0 || firedAt < 0 || due < firedAt || due - firedAt > Automation.MAX_DELAY) {
			return "invalid pending action timing: seq " + seq + ", fired " + firedAt + ", due " + due;
		}
		if (channel < 0 || channel >= TerminalState.CHANNELS || pulse < 1 || pulse > TerminalBlock.MAX_PULSE_TICKS) {
			return "invalid pending pulse: channel " + channel + ", pulse " + pulse;
		}
		if (action.filter(a -> a.kind() == Automation.ActionKind.MESSAGE && !Automation.validMessage(a.text())).isPresent()) {
			return "invalid pending message";
		}
		return null;
	}

	/**
	 * Whether the automation still has the target and action this was made with.
	 *
	 * @param a the automation now
	 * @return whether it may run for it
	 */
	public boolean matches(Automation a) {
		return a.id().equals(automation) && a.target().equals(target) && a.action().equals(action) && a.channel() == channel && a.pulse() == pulse;
	}
}
