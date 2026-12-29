package dev.grimm.tides.ally;

import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.JsonOps;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Serialization, restart and damaged-data tests. "Restart" means closing one
 * {@link DimensionDataStorage} and reading the same folder with a new one.
 */
class AllyPersistenceTest {

	private static final UUID A = new UUID(0, 1);
	private static final UUID B = new UUID(0, 2);
	private static final UUID C = new UUID(0, 3);

	@TempDir
	Path dataFolder;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private DimensionDataStorage open() {
		DataFixer fixer = DataFixers.getDataFixer();
		return new DimensionDataStorage(new SavedData.Context(null, 0), dataFolder, fixer, RegistryAccess.EMPTY);
	}

	private Path file() {
		return dataFolder.resolve("tides/allies.dat");
	}

	private List<Path> backups() throws IOException {
		try (var files = Files.list(dataFolder.resolve("tides"))) {
			return files.filter(f -> f.getFileName().toString().contains(".damaged-")).toList();
		}
	}

	private static AllyStorage decode(String json) {
		return AllyStorage.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
	}

	private static AllyService service(AllyStorage storage) {
		return new AllyService(storage, () -> {});
	}

	/** One alliance (A, B) and one pending request (C to A). */
	private static AllyStorage sample() {
		AllyStorage storage = new AllyStorage();
		AllyService service = service(storage);
		service.sendRequest(A, B);
		service.acceptRequest(B, A);
		service.sendRequest(C, A);
		return storage;
	}

	private static void assertSample(AllyStorage storage) {
		AllyService service = service(storage);
		assertEquals(List.of(B), service.getAllies(A));
		assertEquals(List.of(A), service.getAllies(B));
		assertEquals(java.util.Set.of(new AllyRequest(C, A)), storage.getPlayerManager(A).getIncomingRequests());
		assertEquals(java.util.Set.of(new AllyRequest(C, A)), storage.getPlayerManager(C).getOutgoingRequests());
		assertTrue(storage.getPlayerManager(A).getOutgoingRequests().isEmpty());
	}

	@Test
	void serializesEachAllianceOnceWithUuidStrings() {
		CompoundTag tag = (CompoundTag) AllyStorage.CODEC.encodeStart(NbtOps.INSTANCE, sample()).getOrThrow();

		assertEquals(1, tag.getIntOr("version", -1));
		assertEquals(1, tag.getListOrEmpty("alliances").size());
		assertEquals(A.toString(), tag.getListOrEmpty("alliances").getCompoundOrEmpty(0).getStringOr("first", ""));
		assertEquals(1, tag.getListOrEmpty("requests").size());
	}

	@Test
	void deserializationRestoresBothSides() {
		Tag tag = AllyStorage.CODEC.encodeStart(NbtOps.INSTANCE, sample()).getOrThrow();
		AllyStorage loaded = AllyStorage.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();

		assertSample(loaded);
		assertFalse(loaded.isDamaged());
		assertFalse(loaded.isDirty());
	}

	@Test
	void changesSurviveRestart() {
		DimensionDataStorage first = open();
		AllyService service = new AllyService(AllyStorage.load(first, dataFolder), () -> {});
		service.sendRequest(A, B);
		service.acceptRequest(B, A);
		service.sendRequest(C, A);
		first.saveAndJoin();
		first.close();

		DimensionDataStorage second = open();
		AllyStorage reloaded = AllyStorage.load(second, dataFolder);
		assertSample(reloaded);

		// Removal and denial must persist too.
		service(reloaded).removeAlly(B, A);
		service(reloaded).denyRequest(A, C);
		reloaded.setDirty();
		second.saveAndJoin();
		second.close();

		AllyStorage last = AllyStorage.load(open(), dataFolder);
		assertTrue(service(last).getAllies(A).isEmpty());
		assertTrue(service(last).getAllies(B).isEmpty());
		assertTrue(last.getPlayerManager(A).getIncomingRequests().isEmpty());
	}

	@Test
	void everySuccessfulChangeMarksDirtyAndRequestsSave() {
		AllyStorage storage = new AllyStorage();
		int[] saves = {0};
		AllyService service = new AllyService(storage, () -> saves[0]++);

		service.sendRequest(A, B);
		assertTrue(storage.isDirty());
		service.denyRequest(B, A);
		service.sendRequest(A, B);
		service.acceptRequest(B, A);
		service.removeAlly(A, B);
		assertEquals(5, saves[0]);

		service.removeAlly(A, B);
		service.acceptRequest(B, A);
		assertEquals(5, saves[0], "Failed operations must not save");
	}

	@Test
	void missingFileStartsEmptyWithoutBackup() {
		AllyStorage storage = AllyStorage.load(open(), dataFolder);

		assertTrue(service(storage).getAllies(A).isEmpty());
		assertFalse(Files.exists(dataFolder.resolve("tides")));
	}

	@Test
	void unreadableFileIsBackedUpAndStartsEmpty() throws IOException {
		Files.createDirectories(file().getParent());
		Files.writeString(file(), "not nbt");

		AllyStorage storage = AllyStorage.load(open(), dataFolder);

		assertTrue(service(storage).getAllies(A).isEmpty());
		assertEquals(1, backups().size());
		assertEquals("not nbt", Files.readString(backups().get(0)));
	}

	@Test
	void fileWithoutDataTagIsBackedUp() throws IOException {
		Files.createDirectories(file().getParent());
		NbtIo.writeCompressed(new CompoundTag(), file());

		assertNotNull(AllyStorage.load(open(), dataFolder));
		assertEquals(1, backups().size());
	}

	@Test
	void invalidEntriesAreSkippedAndValidOnesKept() {
		String a = A.toString(), b = B.toString(), c = C.toString();
		AllyStorage storage = decode("""
				{"version":1,
				 "alliances":[{"first":"%1$s","second":"%2$s"},{"first":"junk","second":"%2$s"},
				              {"first":"%1$s","second":"%1$s"},{"first":"%1$s"},7],
				 "requests":[{"sender":"%3$s","target":"%1$s"},{"sender":"%1$s","target":"%2$s"},
				             {"sender":"%1$s","target":"%3$s"},{"sender":5,"target":"%1$s"}]}
				""".formatted(a, b, c));

		// Also dropped: a request between allies, and one crossing an earlier request.
		assertSample(storage);
		assertTrue(storage.isDamaged());
	}

	@Test
	void wrongShapeOrVersionLoadsNothing() {
		for (String json : List.of("[]", "\"text\"", "{}", "{\"version\":1,\"alliances\":3,\"requests\":{}}",
				"{\"version\":99,\"alliances\":[{\"first\":\"" + A + "\",\"second\":\"" + B + "\"}]}")) {
			AllyStorage storage = decode(json);
			assertTrue(storage.isDamaged(), json);
			assertTrue(service(storage).getAllies(A).isEmpty(), json);
		}
	}

	@Test
	void newerVersionFileIsPreserved() throws IOException {
		CompoundTag data = new CompoundTag();
		data.putInt("version", 99);
		CompoundTag root = new CompoundTag();
		root.put("data", data);
		Files.createDirectories(file().getParent());
		NbtIo.writeCompressed(root, file());
		byte[] original = Files.readAllBytes(file());

		DimensionDataStorage storage = open();
		AllyStorage.load(storage, dataFolder);
		storage.saveAndJoin();

		assertEquals(1, backups().size());
		assertArrayEquals(original, Files.readAllBytes(backups().get(0)));
	}

	@Test
	void playerNamesSurviveSerialization() {
		AllyStorage storage = sample();
		service(storage).rememberPlayer(A, "Alice");
		Tag tag = AllyStorage.CODEC.encodeStart(NbtOps.INSTANCE, storage).getOrThrow();
		AllyStorage loaded = AllyStorage.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();

		assertEquals("Alice", service(loaded).nameOf(A));
		assertSample(loaded);
		assertFalse(loaded.isDamaged());
	}

	@Test
	void dataWithoutPlayerNamesIsNotDamaged() {
		assertFalse(decode("{\"version\":1,\"alliances\":[],\"requests\":[]}").isDamaged());
		assertTrue(decode("{\"version\":1,\"alliances\":[],\"requests\":[],\"players\":[{\"name\":\"x\"}]}").isDamaged());
	}
}
