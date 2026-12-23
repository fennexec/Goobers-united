package dev.nextech.mod.content.energy;

import com.mojang.serialization.JsonOps;
import com.google.gson.JsonObject;
import dev.nextech.core.energy.StorageMode;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The {@code nextech:battery_claim} item component (docs/BATTERY_BANKS.md §3.1). */
class BatteryClaimTest {
	@Test
	void roundTripsAndDisplayFieldsAreOptional() {
		BatteryClaim claim = new BatteryClaim(UUID.randomUUID(), 71_000, StorageMode.INPUT_ONLY);
		var json = BatteryClaim.CODEC.encodeStart(JsonOps.INSTANCE, claim).getOrThrow();
		assertEquals(claim, BatteryClaim.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
		JsonObject bare = new JsonObject();
		bare.addProperty("claim", claim.claim().toString());
		BatteryClaim onlyId = BatteryClaim.CODEC.parse(JsonOps.INSTANCE, bare).getOrThrow();
		assertEquals(new BatteryClaim(claim.claim(), 0, StorageMode.BOTH), onlyId, "the server needs only the id");
	}

	@Test
	void malformedComponentsDoNotDecode() {
		JsonObject noId = new JsonObject();
		noId.addProperty("shown_stored", 100_000);
		assertTrue(BatteryClaim.CODEC.parse(JsonOps.INSTANCE, noId).isError());
		JsonObject badId = new JsonObject();
		badId.addProperty("claim", "not-a-uuid");
		assertTrue(BatteryClaim.CODEC.parse(JsonOps.INSTANCE, badId).isError());
		JsonObject badMode = new JsonObject();
		badMode.addProperty("claim", UUID.randomUUID().toString());
		badMode.addProperty("shown_mode", "TURBO");
		assertTrue(BatteryClaim.CODEC.parse(JsonOps.INSTANCE, badMode).isError());
	}
}
