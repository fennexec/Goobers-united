package dev.nextech.mod.device;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.core.device.PlacementClaim;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** NBT form of a {@link PlacementClaim} (block-entity key {@code nextech:placement_claim}, docs/BATTERY_BANKS.md §8.3). */
public final class PlacementClaimNbt {
	private PlacementClaimNbt() {
	}

	/**
	 * Encodes a claim as stored in block-entity data.
	 *
	 * @param claim the claim
	 * @return the tag
	 */
	public static CompoundTag encode(PlacementClaim claim) {
		CompoundTag tag = new CompoundTag();
		tag.putString("owner", claim.owner().toString());
		tag.putString("dim", claim.location().dimension().toString());
		tag.putInt("x", claim.location().x());
		tag.putInt("y", claim.location().y());
		tag.putInt("z", claim.location().z());
		tag.putLong("placed_at", claim.placedAt());
		if (claim.id() != null) {
			tag.putString("id", claim.id().toString());
		}
		return tag;
	}

	/**
	 * Decodes a stored claim strictly.
	 *
	 * @param tag the tag
	 * @return the claim
	 * @throws IllegalArgumentException if anything is missing or invalid (negative time included)
	 */
	public static PlacementClaim decode(CompoundTag tag) {
		UUID owner = UUID.fromString(tag.getString("owner").orElseThrow(() -> new IllegalArgumentException("missing owner")));
		DeviceLocation location = new DeviceLocation(NamespacedId.parse(tag.getString("dim").orElseThrow(() -> new IllegalArgumentException("missing dim"))),
				tag.getInt("x").orElseThrow(() -> new IllegalArgumentException("missing x")),
				tag.getInt("y").orElseThrow(() -> new IllegalArgumentException("missing y")),
				tag.getInt("z").orElseThrow(() -> new IllegalArgumentException("missing z")));
		long placedAt = tag.getLong("placed_at").orElseThrow(() -> new IllegalArgumentException("missing placed_at"));
		DeviceId id = tag.getString("id").map(DeviceId::parse).orElse(null);
		return new PlacementClaim(owner, location, placedAt, id);
	}
}
