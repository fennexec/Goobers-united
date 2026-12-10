package dev.nextech.mod.platform;

import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceType;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.plugin.NexTechRegistrar;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** M4.5: access policies registered through the plugin registrar; M5.2: message capability checks. */
class NexTechServicesImplTest {
	@Test
	void accessPoliciesAreCollectedInIdOrderAndOnlyDuringRegistration() {
		NexTechServicesImpl services = new NexTechServicesImpl();
		NexTechRegistrar registrar = services.registrar("testmod");
		AccessPolicy allow = view -> true;
		AccessPolicy deny = view -> false;
		assertSame(deny, registrar.accessPolicy(NamespacedId.of("testmod", "z_deny"), deny));
		registrar.accessPolicy(NamespacedId.of("testmod", "a_allow"), allow);
		assertThrows(IllegalArgumentException.class, () -> registrar.accessPolicy(NamespacedId.of("testmod", "a_allow"), allow));
		assertEquals(List.of(NamespacedId.of("testmod", "a_allow"), NamespacedId.of("testmod", "z_deny")),
				List.copyOf(services.accessPolicies().keySet()));
		assertThrows(UnsupportedOperationException.class, () -> services.accessPolicies().clear());
		services.freeze();
		assertThrows(IllegalStateException.class, () -> registrar.accessPolicy(NamespacedId.of("testmod", "late"), allow));
		NexTechServicesImpl full = new NexTechServicesImpl();
		NexTechRegistrar r = full.registrar("many");
		for (int i = 0; i < 64; i++) {
			r.accessPolicy(NamespacedId.of("many", "p" + i), allow);
		}
		assertThrows(IllegalArgumentException.class, () -> r.accessPolicy(NamespacedId.of("many", "p64"), allow));
	}

	@Test
	void receiverAndSenderCapabilitiesNeedTheNetworkDeviceCapability() {
		NexTechServicesImpl services = new NexTechServicesImpl();
		NexTechRegistrar r = services.registrar("testmod");
		r.capability(NexTechCapabilities.NETWORK_DEVICE);
		r.capability(NexTechCapabilities.MESSAGE_RECEIVER);
		r.capability(NexTechCapabilities.NETWORK_SENDER);
		IllegalArgumentException receiverOnly = assertThrows(IllegalArgumentException.class, () -> r.deviceType(
				DeviceType.builder(NamespacedId.of("testmod", "receiver")).capability(NexTechCapabilities.MESSAGE_RECEIVER).build()));
		assertTrue(receiverOnly.getMessage().startsWith("testmod: "), receiverOnly.getMessage());
		assertTrue(receiverOnly.getMessage().contains("nextech:network_device"));
		assertThrows(IllegalArgumentException.class, () -> r.deviceType(
				DeviceType.builder(NamespacedId.of("testmod", "sender")).capability(NexTechCapabilities.NETWORK_SENDER).build()));
		DeviceType ok = DeviceType.builder(NamespacedId.of("testmod", "both")).capability(NexTechCapabilities.NETWORK_DEVICE)
				.capability(NexTechCapabilities.MESSAGE_RECEIVER).capability(NexTechCapabilities.NETWORK_SENDER).build();
		assertSame(ok, r.deviceType(ok));
		assertTrue(services.network().isEmpty(), "no server running");
	}
}
