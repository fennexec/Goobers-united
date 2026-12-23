package dev.nextech.core.storage;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransferWireTest {
	static final UUID T = new UUID(3, 3);

	@Test
	void textRoundTrips() {
		StoredFile f = new StoredFile(new UUID(1, 1), "notes", FileFormat.TEXT, "line one\nline two", List.of(), 1, 1, 1);
		TransferWire.Parsed p = TransferWire.parse(TransferWire.file(T, f, "copy of notes", "desk"));
		assertEquals(T, p.transfer().orElseThrow());
		TransferWire.Incoming in = p.file().orElseThrow();
		assertEquals("copy of notes", in.name());
		assertEquals("line one\nline two", in.text());
		assertEquals("desk", in.hostname());
		assertEquals(f.size(), in.size());
	}

	@Test
	void recordsRoundTrip() {
		StoredFile f = new StoredFile(new UUID(1, 1), "report", FileFormat.RECORD, "",
				List.of(new StoredFile.Field("hostname", "desk"), new StoredFile.Field("empty", "")), 1, 1, 1);
		TransferWire.Incoming in = TransferWire.parse(TransferWire.file(T, f, "report", "desk")).file().orElseThrow();
		assertEquals(FileFormat.RECORD, in.format());
		assertEquals(f.fields(), in.fields());
	}

	@Test
	void theLargestFileFitsOneNetworkMessage() {
		StoredFile f = new StoredFile(new UUID(1, 1), "x".repeat(StoredFile.MAX_NAME), FileFormat.TEXT, "€".repeat(StoredFile.MAX_BYTES / 3), List.of(),
				1, 1, 1);
		String m = TransferWire.file(T, f, "€".repeat(StoredFile.MAX_NAME), "h".repeat(40));
		int bytes = m.getBytes(StandardCharsets.UTF_8).length;
		assertTrue(bytes <= TransferWire.MAX_MESSAGE_BYTES && TransferWire.MAX_MESSAGE_BYTES < 4096, "bytes: " + bytes);
		assertTrue(TransferWire.parse(m).file().isPresent());
	}

	@Test
	void malformedFilesAreRefusedWithAReasonWhenTheIdIsReadable() {
		assertTrue(TransferWire.parse("garbage").transfer().isEmpty(), "no id: no answer possible");
		assertTrue(TransferWire.parse("f1\nnot-a-uuid\ntxt\nn\nh\nx").transfer().isEmpty());
		TransferWire.Parsed badFormat = TransferWire.parse("f1\n" + T + "\nexe\nn\nh\nx");
		assertEquals(T, badFormat.transfer().orElseThrow());
		assertEquals("unsupported format", badFormat.problem());
		assertTrue(TransferWire.parse("f1\n" + T + "\ntxt\n../etc\nh\nx").problem().startsWith("invalid name"));
		assertTrue(TransferWire.parse("f1\n" + T + "\ntxt\nn\nh\n" + "x".repeat(StoredFile.MAX_BYTES + 1)).problem().startsWith("invalid content"));
		assertTrue(TransferWire.parse("f1\n" + T + "\ntxt\nn\nh\na\u0000b").problem().startsWith("invalid content"));
		assertTrue(TransferWire.parse("f1\n" + T + "\nrec\nn\nh\nno tab here").problem().startsWith("invalid content"));
		List<String> lines = new ArrayList<>();
		for (int i = 0; i <= StoredFile.MAX_FIELDS; i++) {
			lines.add("k" + i + "\tv");
		}
		assertTrue(TransferWire.parse("f1\n" + T + "\nrec\nn\nh\n" + String.join("\n", lines)).problem().contains("too many"));
		assertEquals("too large", TransferWire.parse("f1\n" + T + "\n" + "x".repeat(5000)).problem());
		assertFalse(TransferWire.parse("f1\n" + T + "\ntxt\nn\nh").file().isPresent(), "a missing part");
	}

	@Test
	void answersAreStrict() {
		assertEquals(new TransferWire.Answer(T, true, ""), TransferWire.answer(TransferWire.stored(T)).orElseThrow());
		TransferWire.Answer no = TransferWire.answer(TransferWire.refused(T, "not enough storage")).orElseThrow();
		assertFalse(no.stored());
		assertEquals("not enough storage", no.reason());
		assertTrue(TransferWire.answer("f1\n" + T + "\nmaybe").isEmpty());
		assertTrue(TransferWire.answer("f1\n" + T + "\nok\nextra").isEmpty());
		assertTrue(TransferWire.answer("f1\nnope\nok").isEmpty());
		assertTrue(TransferWire.answer("x".repeat(1000)).isEmpty());
		assertEquals(Transfer.MAX_REASON, TransferWire.answer(TransferWire.refused(T, "r".repeat(500))).orElseThrow().reason().length(), "bounded");
	}
}
