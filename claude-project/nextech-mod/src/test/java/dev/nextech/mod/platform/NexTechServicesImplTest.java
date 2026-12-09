package dev.nextech.mod.platform;

import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.network.AccessPolicy;
import dev.nextech.api.plugin.NexTechRegistrar;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** M4.5: access policies registered through the plugin registrar. */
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
}
