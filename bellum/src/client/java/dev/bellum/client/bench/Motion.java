package dev.bellum.client.bench;

import dev.bellum.bench.Act;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * How far a piece of work is, this very moment.
 *
 * @param done   0 to 1
 * @param angle  of a crank, in turns
 * @param stroke 0 to 1 in the direction that cuts
 * @param carry  how far what is carried is from where it lay, in the bench's millimetres
 * @param aim    where the hammer hovers, beside its pin
 * @param lifted 1 if the hammer is up, 0 when it strikes
 * @param tilt   degrees that a file or saw is off its line
 * @param own    whether this is one's own work
 */
record Motion(float done, float angle, float stroke, Vector3f carry, Vector3f aim, float lifted, float tilt, boolean own) {
	/** What others see: no more than how far it is is sent, and all else follows from that. */
	static Motion of(Act act, float done) {
		float turns = done * act.times();
		float part = turns - Mth.floor(turns);
		return new Motion(done, turns, part < 0.6f ? part / 0.6f : 1 - (part - 0.6f) / 0.4f, Layout.path(act, done), new Vector3f(), Mth.clamp(5 * Math.min(part, 1 - part), 0, 1), 0, false);
	}
}
