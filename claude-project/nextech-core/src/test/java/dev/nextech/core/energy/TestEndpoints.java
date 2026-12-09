package dev.nextech.core.energy;

import dev.nextech.api.energy.EnergyConnector;
import dev.nextech.api.energy.EnergyConsumer;
import dev.nextech.api.energy.EnergyProducer;
import dev.nextech.api.energy.EnergyUnits;
import dev.nextech.api.id.NamespacedId;

/** Recording endpoints used to verify the engine's accounting independently. */
final class TestEndpoints {
	private TestEndpoints() {
	}

	static class Producer implements EnergyProducer {
		long max;
		long offer;
		boolean enabled = true;
		long lastAccepted;
		long totalAccepted;

		Producer(long offer) {
			this.max = offer;
			this.offer = offer;
		}

		@Override
		public long maxProduction() {
			return max;
		}

		@Override
		public long offer() {
			return offer;
		}

		@Override
		public boolean enabled() {
			return enabled;
		}

		@Override
		public void onProduced(long accepted) {
			if (accepted < 0 || accepted > Math.max(0, Math.min(offer, max))) {
				throw new AssertionError("producer got " + accepted + " for offer " + offer);
			}
			lastAccepted = accepted;
			totalAccepted += accepted;
		}
	}

	static final class Consumer implements EnergyConsumer {
		long max;
		long request;
		int priority;
		boolean partial = true;
		boolean enabled = true;
		long lastReceived = -1;
		long totalReceived;

		Consumer(long request) {
			this(request, 0);
		}

		Consumer(long request, int priority) {
			this.max = request;
			this.request = request;
			this.priority = priority;
		}

		@Override
		public long maxConsumption() {
			return max;
		}

		@Override
		public long request() {
			return request;
		}

		@Override
		public int priority() {
			return priority;
		}

		@Override
		public boolean acceptsPartial() {
			return partial;
		}

		@Override
		public boolean enabled() {
			return enabled;
		}

		@Override
		public void onReceived(long received, long requested) {
			if (received < 0 || received > requested) {
				throw new AssertionError("consumer got " + received + " of " + requested);
			}
			lastReceived = received;
			totalReceived += received;
		}
	}

	record Cable(long transferCapacity, int lossPpm, NamespacedId channel) implements EnergyConnector {
		static Cable of(long capacity) {
			return new Cable(capacity, 0, STANDARD);
		}

		static Cable unlimited() {
			return new Cable(EnergyUnits.UNLIMITED, 0, STANDARD);
		}

		static Cable lossy(long capacity, int lossPpm) {
			return new Cable(capacity, lossPpm, STANDARD);
		}
	}
}
