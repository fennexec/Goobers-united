package dev.nextech.gametest;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.DeviceDiagnostics;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.device.DeviceStatus;
import dev.nextech.api.device.OrphanReason;
import dev.nextech.mod.NexTechRuntime;
import dev.nextech.mod.content.NexTechBuiltinPlugin;
import dev.nextech.mod.content.NexTechContent;
import dev.nextech.mod.content.diagnostic.DiagnosticDeviceBlockEntity;
import dev.nextech.mod.content.diagnostic.DiagnosticState;
import dev.nextech.mod.device.DeviceManager;
import dev.nextech.mod.device.persist.DeviceRegistrySavedData;
import dev.nextech.mod.device.state.DeviceStateSavedData;
import dev.nextech.mod.platform.Ids;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * In-world integration tests for the device identity system. They run on a real (headless)
 * dedicated server via {@code ./gradlew :nextech-mod:runGameTest}.
 */
public final class DeviceLifecycleGameTests {
	private static final BlockPos A = new BlockPos(1, 1, 1);
	private static final BlockPos B = new BlockPos(3, 1, 1);

	private static DeviceManager manager() {
		return NexTechRuntime.devices().orElseThrow(() -> new IllegalStateException("device manager not running"));
	}

	private static DiagnosticDeviceBlockEntity host(GameTestHelper helper, BlockPos relative) {
		return helper.getBlockEntity(relative, DiagnosticDeviceBlockEntity.class);
	}

	private static DeviceLocation location(GameTestHelper helper, BlockPos relative) {
		return Ids.location(helper.getLevel().dimension(), helper.absolutePos(relative));
	}

	private static void check(GameTestHelper helper, boolean condition, String message) {
		helper.assertTrue(condition, Component.literal(message));
	}

	private static Runnable bound(GameTestHelper helper, BlockPos relative, AtomicReference<DeviceId> out) {
		return () -> {
			Optional<DeviceId> id = host(helper, relative).deviceId();
			check(helper, id.isPresent(), "host at " + relative + " not bound yet");
			out.set(id.get());
		};
	}

	private static void command(GameTestHelper helper, String command) {
		ServerLevel level = helper.getLevel();
		level.getServer().getCommands().performPrefixedCommand(
				level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput(), command);
	}

	private static String coords(GameTestHelper helper, BlockPos relative) {
		BlockPos p = helper.absolutePos(relative);
		return p.getX() + " " + p.getY() + " " + p.getZ();
	}

	private static DeviceInfo record(DeviceId id) {
		return manager().find(id).orElseThrow(() -> new IllegalStateException("no record for " + id));
	}

	@GameTest(maxTicks = 100)
	public void placedDeviceGetsIdentityAndExposesCapabilities(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> {
					DeviceInfo info = record(id.get());
					check(helper, info.status() == DeviceStatus.ACTIVE, "status " + info.status());
					check(helper, info.location().equals(location(helper, A)), "location " + info.location());
					check(helper, info.typeId().equals(NexTechBuiltinPlugin.DIAGNOSTIC_DEVICE.id()), "type " + info.typeId());
					check(helper, manager().findAt(location(helper, A)).map(DeviceInfo::id).equals(Optional.of(id.get())), "findAt");
					// capability discovery through the public API only
					Optional<DeviceDiagnostics> diag = NexTechApi.get().devices().orElseThrow()
							.capability(id.get(), NexTechCapabilities.DIAGNOSTICS);
					check(helper, diag.isPresent(), "diagnostics capability missing");
					List<String> lines = new ArrayList<>();
					diag.get().describe((k, v) -> lines.add(k));
					check(helper, lines.contains("host") && lines.contains("inspections"), "diagnostic lines " + lines);
					check(helper, NexTechApi.get().deviceTypes().get(info.typeId()).orElseThrow().declares(NexTechCapabilities.DIAGNOSTICS),
							"type must declare diagnostics");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void breakingDeviceDeletesRecordAndState(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> {
					manager().states().put(id.get(), DiagnosticState.SPEC, new DiagnosticState(5, 1));
					helper.setBlock(A, Blocks.AIR);
					check(helper, manager().find(id.get()).isEmpty(), "record must be deleted on removal");
					check(helper, manager().states().get(id.get(), DiagnosticState.SPEC).inspections() == 0, "state must be deleted");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void clonedDeviceGetsNewIdentity(GameTestHelper helper) {
		AtomicReference<DeviceId> original = new AtomicReference<>();
		AtomicReference<DeviceId> copy = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, original))
				.thenExecute(() -> command(helper, "clone " + coords(helper, A) + " " + coords(helper, A) + " " + coords(helper, B)))
				.thenWaitUntil(() -> {
					bound(helper, B, copy).run();
					check(helper, !copy.get().equals(original.get()), "copy still has the original id");
				})
				.thenExecute(() -> {
					DeviceInfo o = record(original.get());
					check(helper, o.location().equals(location(helper, A)) && o.status() == DeviceStatus.ACTIVE, "original changed: " + o);
					check(helper, record(copy.get()).location().equals(location(helper, B)), "copy record location");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void cloneOverExistingDeviceOrphansReplacedRecord(GameTestHelper helper) {
		AtomicReference<DeviceId> a = new AtomicReference<>();
		AtomicReference<DeviceId> b = new AtomicReference<>();
		AtomicReference<DeviceId> copy = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.setBlock(B, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, a))
				.thenWaitUntil(bound(helper, B, b))
				// /clone replaces the target with flag 256: no removal callback reaches B's host
				.thenExecute(() -> command(helper, "clone " + coords(helper, A) + " " + coords(helper, A) + " " + coords(helper, B)))
				.thenWaitUntil(() -> {
					bound(helper, B, copy).run();
					check(helper, !copy.get().equals(b.get()) && !copy.get().equals(a.get()), "copy must get a fresh id");
				})
				.thenExecute(() -> {
					DeviceInfo old = record(b.get());
					check(helper, old.status() == DeviceStatus.ORPHANED && old.orphanReason().equals(Optional.of(OrphanReason.REPLACED)),
							"replaced record should be ORPHANED(REPLACED) but is " + old.status() + " " + old.orphanReason());
					check(helper, record(a.get()).status() == DeviceStatus.ACTIVE, "source must stay active");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void corruptIdInBlockEntityDataIsReplacedNotTrusted(GameTestHelper helper) {
		AtomicReference<DeviceId> before = new AtomicReference<>();
		AtomicReference<DeviceId> after = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, before))
				.thenExecute(() -> command(helper, "data merge block " + coords(helper, A) + " {\"nextech:device_id\":\"not-a-uuid\"}"))
				.thenWaitUntil(() -> {
					bound(helper, A, after).run();
					check(helper, !after.get().equals(before.get()), "expected a new id after corrupt data");
				})
				.thenExecute(() -> check(helper, record(before.get()).orphanReason().equals(Optional.of(OrphanReason.REPLACED)),
						"old record should be ORPHANED(REPLACED)"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void missingRegistryEntryIsRepairedWithSameId(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> {
					// simulate a lost registry entry while the host keeps its id
					manager().registry().markOrphaned(id.get(), OrphanReason.HOST_MISSING);
					manager().registry().purgeOrphans(r -> r.id().equals(id.get()));
					check(helper, manager().find(id.get()).isEmpty(), "record should be gone");
					NexTechRuntime.queueHost(host(helper, A));
				})
				.thenWaitUntil(() -> check(helper, manager().find(id.get()).map(DeviceInfo::status).equals(Optional.of(DeviceStatus.ACTIVE)),
						"record not repaired"))
				.thenExecute(() -> check(helper, host(helper, A).deviceId().equals(Optional.of(id.get())), "host id must not change"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void silentlyRemovedHostIsDetectedByLivenessSweep(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> helper.getLevel().setBlock(helper.absolutePos(A), Blocks.AIR.defaultBlockState(),
						Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS))
				.thenExecute(() -> check(helper, record(id.get()).status() == DeviceStatus.ACTIVE, "no removal callback expected"))
				.thenWaitUntil(() -> {
					DeviceInfo info = record(id.get());
					check(helper, info.status() == DeviceStatus.ORPHANED && info.orphanReason().equals(Optional.of(OrphanReason.HOST_LOST)),
							"sweep has not orphaned it yet: " + info.status());
				})
				.thenSucceed();
	}

	// Isolated batch: the handler makes every device in the chunk dormant, which would disturb energy measurements of other tests.
	@GameTest(maxTicks = 100, environment = "nextech-gametest:chunk_isolated_identity")
	public void chunkUnloadHandlerKeepsDeviceDormantAndReloadRestoresIt(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> {
					// Drives NexTech's chunk event handlers with the real chunk. A real unload is covered by
					// scripts/server-integration-test.sh.
					ServerLevel level = helper.getLevel();
					LevelChunk chunk = level.getChunkAt(helper.absolutePos(A));
					manager().chunkUnloaded(level, chunk);
					check(helper, record(id.get()).status() == DeviceStatus.DORMANT, "expected DORMANT");
					check(helper, manager().capability(id.get(), NexTechCapabilities.DIAGNOSTICS).isEmpty(), "dormant device exposes capabilities");
					manager().chunkLoaded(level, chunk);
				})
				.thenWaitUntil(() -> check(helper, record(id.get()).status() == DeviceStatus.ACTIVE, "expected ACTIVE after reload"))
				.thenExecute(() -> check(helper, manager().capability(id.get(), NexTechCapabilities.DIAGNOSTICS).isPresent(), "capability after reload"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 100)
	public void registryAndStateSurviveSerializationRoundTrip(GameTestHelper helper) {
		AtomicReference<DeviceId> id = new AtomicReference<>();
		helper.setBlock(A, NexTechContent.DIAGNOSTIC_DEVICE);
		helper.startSequence()
				.thenWaitUntil(bound(helper, A, id))
				.thenExecute(() -> {
					manager().states().put(id.get(), DiagnosticState.SPEC, new DiagnosticState(3, 77));
					DeviceRegistrySavedData registryCopy = DeviceRegistrySavedData.parse(manager().registryData().write(), (r, t) -> { });
					dev.nextech.core.device.DeviceRegistry restored = new dev.nextech.core.device.DeviceRegistry(
							java.util.UUID::randomUUID, () -> 0, e -> { });
					registryCopy.attach(restored);
					check(helper, restored.get(id.get()).map(r -> r.location().equals(location(helper, A))).orElse(false), "record lost");
					check(helper, restored.get(id.get()).orElseThrow().status() == DeviceStatus.DORMANT, "reloaded records start DORMANT");
					DeviceStateSavedData stateCopy = DeviceStateSavedData.parse(manager().states().write());
					check(helper, stateCopy.get(id.get(), DiagnosticState.SPEC).equals(new DiagnosticState(3, 77)), "state lost");
				})
				.thenSucceed();
	}
}
