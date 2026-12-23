package dev.nextech.mod.automation;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.nextech.api.feature.Feature;

/**
 * A device feature named in an automation. Only its form is checked when it is read: whether the device type
 * still declares it is decided when it is used, so an automation outlives the mod that adds its device.
 *
 * @param feature the feature's id
 * @param value   a value: the one to set, wait for or require; "" where none belongs (a level, an event, any change)
 */
public record FeatureRef(String feature, String value) {
	/** Codec, validated. */
	public static final Codec<FeatureRef> CODEC = RecordCodecBuilder.<FeatureRef>create(i -> i.group(
			Codec.STRING.fieldOf("feature").forGetter(FeatureRef::feature),
			Codec.STRING.optionalFieldOf("value", "").forGetter(FeatureRef::value)
	).apply(i, FeatureRef::new)).validate(r -> r.valid() ? DataResult.success(r) : DataResult.error(() -> "invalid feature: " + r));

	/** @return whether both have the form of a feature's id and value */
	public boolean valid() {
		return Feature.valid(feature, Feature.MAX_ID) && (value.isEmpty() || Feature.valid(value, Feature.MAX_VALUE));
	}
}
