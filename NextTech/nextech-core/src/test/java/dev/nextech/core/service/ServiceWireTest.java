package dev.nextech.core.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServiceWireTest {
	static final UUID R = new UUID(7, 7);

	@Test
	void requestsRoundTrip() {
		ServiceWire.ParsedRequest s = ServiceWire.parseRequest(ServiceWire.request(R, ServiceWire.Operation.STATUS, 3));
		assertEquals(new ServiceWire.Request(R, ServiceWire.Operation.STATUS, 3), s.request().orElseThrow());
		assertEquals(new ServiceWire.Request(R, ServiceWire.Operation.INFO, 0),
				ServiceWire.parseRequest(ServiceWire.request(R, ServiceWire.Operation.INFO, 0)).request().orElseThrow());
		assertTrue(ServiceWire.parseRequest("s1\n" + R + "\ninfo\n0").request().isEmpty(), "info has no argument");
		ServiceWire.ParsedRequest a = ServiceWire.parseRequest(ServiceWire.request(R, ServiceWire.Operation.ACCESS, 0));
		assertEquals(new ServiceWire.Request(R, ServiceWire.Operation.ACCESS, 0), a.request().orElseThrow());
		assertEquals("", a.problem());
	}

	@Test
	void malformedRequestsAreRejectedWithTheirIdWhenReadable() {
		String id = R.toString();
		for (String bad : List.of("", "s1", "s1\n" + id, "s2\n" + id + "\nstatus\n0", "s1\n" + id + "\nstatus", "s1\n" + id + "\nstatus\n0\nx",
				"s1\n" + id + "\naccess\n1", "s1\n" + id + "\nstatus\n-1", "s1\n" + id + "\nstatus\n01", "s1\n" + id + "\nstatus\n8",
				"s1\n" + id + "\nstatus\n99999999999", "s1\n" + id + "\nstatus\n1e2", "s1\n" + id + "\nSTATUS\n0", "s1\n" + id + "\ncontrol\nx")) {
			ServiceWire.ParsedRequest p = ServiceWire.parseRequest(bad);
			assertTrue(p.request().isEmpty(), bad);
			assertFalse(p.problem().isEmpty(), bad);
		}
		assertEquals(R, ServiceWire.parseRequest("s1\n" + id + "\nfly").id().orElseThrow());
		assertEquals("unknown operation", ServiceWire.parseRequest("s1\n" + id + "\nfly").problem());
		assertEquals("no such page", ServiceWire.parseRequest("s1\n" + id + "\nstatus\n8").problem());
		// a non-canonical id is not an id
		assertTrue(ServiceWire.parseRequest("s1\n" + new UUID(0xabcL, 0xdefL).toString().toUpperCase() + "\naccess").id().isEmpty());
		assertTrue(ServiceWire.parseRequest("s1\n1-1-1-1-1\naccess").id().isEmpty());
	}

	@Test
	void oversizedRequestsAreRejectedBeforeAnythingElse() {
		String big = ServiceWire.request(R, ServiceWire.Operation.ACCESS, 0) + "x".repeat(ServiceWire.MAX_REQUEST_BYTES);
		ServiceWire.ParsedRequest p = ServiceWire.parseRequest(big);
		assertEquals("too large", p.problem());
		assertTrue(p.id().isEmpty());
	}

	@Test
	void repliesRoundTrip() {
		ServiceWire.Reply r = ServiceWire.parseReply(ServiceWire.reply(R, ServiceWire.Code.DENIED, "no access\nreally")).orElseThrow();
		assertEquals(ServiceWire.Code.DENIED, r.code());
		assertEquals("no accessreally", r.body(), "a reason is one line");
		assertEquals("", ServiceWire.parseReply(ServiceWire.reply(R, ServiceWire.Code.PENDING, "")).orElseThrow().body());
		assertTrue(ServiceWire.parseReply("s1\n" + R + "\nmaybe").isEmpty());
		assertTrue(ServiceWire.parseReply("s1\nnot-an-id\nok").isEmpty());
		assertTrue(ServiceWire.parseReply("s1\n" + R).isEmpty());
		assertTrue(ServiceWire.parseReply("s1\n" + R + "\nok\n" + "x".repeat(ServiceWire.MAX_REPLY_BYTES)).isEmpty());
	}

	private static StatusReport bigReport(int devices) {
		List<StatusReport.Field> summary = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			summary.add(new StatusReport.Field("€".repeat(40), "€".repeat(100), StatusReport.Tone.GOOD));
		}
		List<String> problems = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			problems.add("🔥".repeat(100)); // 4-byte characters
		}
		List<StatusReport.DeviceLine> lines = new ArrayList<>();
		for (int i = 0; i < devices; i++) {
			lines.add(new StatusReport.DeviceLine("€".repeat(100), "€".repeat(100), "€".repeat(100), StatusReport.Tone.BAD));
		}
		return StatusReport.of(42, summary, problems, lines);
	}

	@Test
	void theLargestPagesFitOneMessageAndRoundTrip() {
		StatusReport report = bigReport(500);
		assertEquals(StatusReport.MAX_PAGES, report.pages());
		assertEquals(500 - StatusReport.MAX_DEVICES, report.unlisted());
		assertEquals(20 - StatusReport.MAX_PROBLEMS, report.moreProblems());
		for (int p = 0; p < report.pages(); p++) {
			StatusReport.Page page = report.page(p).orElseThrow();
			String message = ServiceWire.status(R, page);
			assertTrue(message.getBytes(StandardCharsets.UTF_8).length <= ServiceWire.MAX_REPLY_BYTES, "page " + p);
			ServiceWire.Reply reply = ServiceWire.parseReply(message).orElseThrow();
			assertEquals(ServiceWire.Code.OK, reply.code());
			assertEquals(page, ServiceWire.parseStatus(reply.body()).orElseThrow(), "page " + p);
		}
		assertTrue(report.page(StatusReport.MAX_PAGES).isEmpty());
		assertTrue(report.page(-1).isEmpty());
	}

	@Test
	void anEmptyReportHasOnlyTheSummaryPage() {
		StatusReport report = StatusReport.of(1, List.of(new StatusReport.Field("Server", "Base", StatusReport.Tone.ACCENT)), List.of(), List.of());
		assertEquals(1, report.pages());
		StatusReport.Page page = ServiceWire.parseStatus(ServiceWire.parseReply(ServiceWire.status(R, report.page(0).orElseThrow()))
				.orElseThrow().body()).orElseThrow();
		assertEquals("Base", page.summary().getFirst().value());
		assertEquals(0, page.deviceTotal());
		assertTrue(report.page(1).isEmpty());
	}

	@Test
	void reportTextIsCleaned() {
		StatusReport.DeviceLine d = new StatusReport.DeviceLine("Bat\ttery\n", " 1 2 3 ", "§cRED", StatusReport.Tone.TEXT);
		assertEquals("Battery", d.name());
		assertEquals("1 2 3", d.where());
		assertEquals("cRED", d.state());
	}

	@Test
	void malformedStatusBodiesAreRejected() {
		String head = "0\t1\t5\t0\t0";
		assertTrue(ServiceWire.parseStatus(head).isPresent());
		for (String bad : List.of("", "0\t1\t5\t0", "1\t1\t5\t0\t0", "0\t0\t5\t0\t0", "0\t9\t5\t0\t0", "0\t1\tx\t0\t0", "0\t1\t5\t-1\t0",
				head + "\nh\tg\tkey", head + "\nh\tz\tk\tv", head + "\nd\tg\ta\tb\tc", head + "\nq\tx", head + "\np\ta\tb",
				head + "\np\t" + "x".repeat(ServiceText.MAX_FIELD_BYTES + 1), head + "\np\tbell\u0007",
				"1\t2\t5\t0\t0\nh\tg\tk\tv", "1\t2\t5\t0\t0\np\tx")) {
			assertTrue(ServiceWire.parseStatus(bad).isEmpty(), bad);
		}
		StringBuilder many = new StringBuilder("1\t2\t5\t13\t0");
		for (int i = 0; i < StatusReport.PER_PAGE + 1; i++) {
			many.append("\nd\tg\ta\tb\tc");
		}
		assertTrue(ServiceWire.parseStatus(many.toString()).isEmpty(), "more devices than a page holds");
	}

	@Test
	void infoRepliesCarryOnlyTheAskersOwnAccess() {
		ServiceWire.Info info = new ServiceWire.Info("Base\tserver", "Status", ServiceWire.Access.PENDING);
		ServiceWire.Reply r = ServiceWire.parseReply(ServiceWire.info(R, info)).orElseThrow();
		assertEquals(ServiceWire.Code.OK, r.code());
		ServiceWire.Info back = ServiceWire.parseInfo(r.body()).orElseThrow();
		assertEquals("Baseserver", back.name(), "a tab cannot split the fields");
		assertEquals(ServiceWire.Access.PENDING, back.access());
		for (String bad : List.of("", "a\tb", "a\tb\tadmin", "a\tb\tview\tx", "a\u0007\tb\tview", "x".repeat(65) + "\tb\tview", "a\nb\tc\tview")) {
			assertTrue(ServiceWire.parseInfo(bad).isEmpty(), bad);
		}
	}
}
