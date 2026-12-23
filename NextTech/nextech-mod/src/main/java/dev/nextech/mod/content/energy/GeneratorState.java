package dev.nextech.mod.content.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.nbt.Tag;

/**
 * A generator's persistent state, kept in its M1 device state (never in block-entity NBT).
 *
 * @param fuel    remaining fuel, FE (what it can still produce)
 * @param enabled whether it may run (a disabled generator offers nothing and burns nothing; absent in
 *                older data: enabled)
 */
public record GeneratorState(long fuel, boolean enabled) {
	public static final Codec<GeneratorState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.LONG.optionalFieldOf("fuel", 0L).forGetter(GeneratorState::fuel),
			Codec.BOOL.optionalFieldOf("enabled", true).forGetter(GeneratorState::enabled)
	).apply(i, GeneratorState::new));

	/**
	 * An enabled generator with this fuel.
	 *
	 * @param fuel the fuel, FE
	 */
	public GeneratorState(long fuel) {
		this(fuel, true);
	}

	public static final DeviceStateSpec<GeneratorState> SPEC = new DeviceStateSpec<>(EnergyDeviceTypes.GENERATOR.id(), CODEC,
			() -> new GeneratorState(0, true), MigrationChain.<Tag>builder("generator_state", 1).build());

	public GeneratorState {
		fuel = Math.max(0, Math.min(GeneratorBlockEntity.MAX_FUEL, fuel));
	}
}
