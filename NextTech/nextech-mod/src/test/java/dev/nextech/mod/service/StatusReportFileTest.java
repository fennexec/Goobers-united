package dev.nextech.mod.service;

import dev.nextech.core.service.StatusReport;
import dev.nextech.core.storage.FileFormat;
import dev.nextech.core.storage.FileStore;
import dev.nextech.core.storage.StoredFile;
import dev.nextech.mod.content.network.LaptopServices;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusReportFileTest {
	static final UUID SERVER = new UUID(30, 1);

	private static TreeMap<Integer, LaptopServices.CachedPage> pages(int devices) {
		List<StatusReport.Field> summary = new ArrayList<>();
		summary.add(new StatusReport.Field("Server", "Plant", StatusReport.Tone.ACCENT));
		for (int i = 0; i < 13; i++) {
			summary.add(new StatusReport.Field("Key" + i, "€".repeat(60), StatusReport.Tone.TEXT));
		}
		List<String> problems = List.of("Generator 1 2 3: out of fuel", "x".repeat(64), "y", "z", "w", "v", "u", "t");
		List<StatusReport.DeviceLine> lines = new ArrayList<>();
		for (int i = 0; i < devices; i++) {
			lines.add(new StatusReport.DeviceLine("Battery", i + " 64 " + i, "50% 50.0k FE/100.0k FE, idle", StatusReport.Tone.GOOD));
		}
		StatusReport report = StatusReport.of(1000, summary, problems, lines);
		TreeMap<Integer, LaptopServices.CachedPage> out = new TreeMap<>();
		for (int p = 0; p < report.pages(); p++) {
			out.put(p, new LaptopServices.CachedPage(report.page(p).orElseThrow(), 1000 + p));
		}
		return out;
	}

	@Test
	void theLargestReportFitsOneRecordFile() {
		List<StoredFile.Field> fields = StatusReportFile.fields("Plant", SERVER, 1200, pages(84)).orElseThrow();
		assertTrue(fields.size() <= StoredFile.MAX_FIELDS);
		assertTrue(StoredFile.size(FileFormat.RECORD, "", fields) <= StoredFile.MAX_BYTES);
		assertEquals("Plant", fields.get(1).value());
		assertTrue(fields.stream().anyMatch(f -> f.key().equals("devices listed") && f.value().endsWith(" of 84")));
		assertTrue(fields.stream().anyMatch(f -> f.key().equals("problems") && f.value().equals("8")), "listed and unlisted problems counted");
		FileStore.Result r = FileStore.empty().createRecord(new UUID(1, 1), "Plant status", fields, 1);
		assertTrue(r.done(), r.refusal());
	}

	@Test
	void aSmallReportListsEveryDevice() {
		List<StoredFile.Field> fields = StatusReportFile.fields("Plant", SERVER, 1200, pages(3)).orElseThrow();
		assertTrue(fields.stream().anyMatch(f -> f.key().equals("devices listed") && f.value().equals("3 of 3")));
		assertTrue(fields.stream().anyMatch(f -> f.key().equals("device 3") && f.value().startsWith("Battery 2 64 2: 50%")));
	}

	@Test
	void withoutTheSummaryPageThereIsNothingToSave() {
		TreeMap<Integer, LaptopServices.CachedPage> only = pages(20);
		only.remove(0);
		assertTrue(StatusReportFile.fields("Plant", SERVER, 1, only).isEmpty());
		assertTrue(StatusReportFile.fields("Plant", SERVER, 1, new TreeMap<>()).isEmpty());
	}

	@Test
	void defaultNamesAreValidFileNames() {
		assertEquals("Plant status", StatusReportFile.defaultName("Plant"));
		assertEquals("a-b-c status", StatusReportFile.defaultName("a/b:c"));
		assertEquals("server status", StatusReportFile.defaultName("..."));
		String longName = StatusReportFile.defaultName("x".repeat(40));
		assertTrue(StoredFile.nameProblem(longName).isEmpty() && longName.length() <= StoredFile.MAX_NAME, longName);
	}
}
