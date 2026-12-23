package dev.nextech.mod.content.energy;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * Whether and how a power switch or generator follows redstone. Stored in the block state (world
 * data, saved with the chunk); absent in older worlds, which read {@link #IGNORE}, so nothing that
 * was built before changes behaviour. Set by sneak-use with an empty hand or the Device Manager.
 *
 * <p>When a mode other than {@link #IGNORE} is chosen, the current input applies at once; after that
 * only a change of the input acts (as a trapdoor), so a hand, the Device Manager or an automation can
 * still set the device and the last change wins.
 */
public enum RedstoneControl implements StringRepresentable {
	/** Redstone does nothing (the default). */
	IGNORE("ignore"),
	/** On (closed, enabled) while powered, off while not. */
	ON_WHEN_POWERED("on_when_powered"),
	/** Off (open, disabled) while powered, on while not. */
	OFF_WHEN_POWERED("off_when_powered");

	/** The block state property. */
	public static final EnumProperty<RedstoneControl> PROPERTY = EnumProperty.create("redstone", RedstoneControl.class);

	private final String name;

	RedstoneControl(String name) {
		this.name = name;
	}

	@Override
	public String getSerializedName() {
		return name;
	}

	/** @return the next mode, for sneak-use */
	public RedstoneControl next() {
		return values()[(ordinal() + 1) % values().length];
	}

	/**
	 * What the device should be for an input.
	 *
	 * @param powered the input
	 * @return on (closed, enabled) or off; meaningless for {@link #IGNORE}
	 */
	public boolean wants(boolean powered) {
		return this == ON_WHEN_POWERED ? powered : !powered;
	}

	/** @return a player's words: "ignored", "on while powered", "off while powered" */
	public String label() {
		return switch (this) {
			case IGNORE -> "ignored";
			case ON_WHEN_POWERED -> "on while powered";
			case OFF_WHEN_POWERED -> "off while powered";
		};
	}
}
