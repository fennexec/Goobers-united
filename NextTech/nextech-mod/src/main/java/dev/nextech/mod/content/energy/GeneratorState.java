package dev.nextech.mod.content.energy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.core.data.MigrationChain;
import dev.nextech.mod.device.state.DeviceStateSpec;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.Tag;

import java.util.Optional;
import java.util.UUID;

/**
 * A generator's persistent state, kept in its M1 device state (never in block-entity NBT).
 *
 * @param fuel    remaining fuel, FE (what it can still produce); a twin or quad generator's cell keeps its share
 * @param enabled whether it may run (a disabled generator offers nothing and burns nothing; absent in
 *                older data: enabled)
 * @param started whether the twin or quad generator it is part of was started (absent: no); means nothing for a single one
 * @param lead    the device that stands for the twin or quad generator this one is part of, if it is another one:
 *                laptops list that device and not this one, also while the chunk is unloaded
 */
public record GeneratorState(long fuel, boolean enabled, boolean started, Optional<UUID> lead) {
	public static final Codec<GeneratorState> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.LONG.optionalFieldOf("fuel", 0L).forGetter(GeneratorState::fuel),
			Codec.BOOL.optionalFieldOf("enabled", true).forGetter(GeneratorState::enabled),
			Codec.BOOL.optionalFieldOf("started", false).forGetter(GeneratorState::started),
			UUIDUtil.CODEC.optionalFieldOf("lead").forGetter(GeneratorState::lead)
	).apply(i, GeneratorState::new));

	/**
	 * An enabled single generator with this fuel.
	 *
	 * @param fuel the fuel, FE
	 */
	public GeneratorState(long fuel) {
		this(fuel, true);
	}

	/**
	 * A single generator.
	 *
	 * @param fuel    the fuel, FE
	 * @param enabled whether it may run
	 */
	public GeneratorState(long fuel, boolean enabled) {
		this(fuel, enabled, false, Optional.empty());
	}

	public static final DeviceStateSpec<GeneratorState> SPEC = new DeviceStateSpec<>(EnergyDeviceTypes.GENERATOR.id(), CODEC,
			() -> new GeneratorState(0, true), MigrationChain.<Tag>builder("generator_state", 1).build());

	public GeneratorState {
		fuel = Math.max(0, Math.min(GeneratorBlockEntity.MAX_FUEL, fuel));
	}
}
