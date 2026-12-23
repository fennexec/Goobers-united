package dev.nextech.core.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The service messages (M11), carried by the existing network engine on the server's service
 * channels: a laptop sends a request, the server answers once.
 *
 * <pre>
 * request: s1\n&lt;request id&gt;\n&lt;operation&gt;[\n&lt;argument&gt;]
 *          status\n&lt;page&gt;   one page of the Status report (0 = summary)
 *          access             ask the owner for access
 *          info               the server's name, services and the asker's own access (no side effect, M11.2)
 *          controls           the exposed control points and their state (CONTROL access, M11.3)
 *          control\n&lt;point&gt; &lt;value&gt;   one control operation on an exposed point (CONTROL access, M11.3)
 * reply:   s1\n&lt;request id&gt;\n&lt;code&gt;[\n&lt;body&gt;]
 *          ok        body: the status page (status), or the info line (info)
 *          granted   access: this laptop already has access
 *          pending   access: the request waits for the owner
 *          full      access: too many requests wait
 *          denied    body: why
 *          bad       body: what is wrong with the request
 *          unavailable body: why the server cannot serve now
 * status page body:
 *          &lt;page&gt;\t&lt;pages&gt;\t&lt;tick&gt;\t&lt;device total&gt;\t&lt;more problems&gt;
 *          h\t&lt;tone&gt;\t&lt;key&gt;\t&lt;value&gt;            summary field (page 0)
 *          p\t&lt;text&gt;                             problem (page 0)
 *          d\t&lt;tone&gt;\t&lt;name&gt;\t&lt;where&gt;\t&lt;state&gt;   device (pages 1+)
 * info body: &lt;name&gt;\t&lt;services&gt;\t&lt;access&gt;   access: none, pending, view or control (only the asker's own)
 * controls body: one line per point: c\t&lt;point&gt;\t&lt;capability&gt;\t&lt;name&gt;\t&lt;where&gt;\t&lt;state&gt;\t&lt;a|u|x&gt;
 *          (available, unavailable now, no longer valid)
 * control replies: ok (body: what it did), denied, not_exposed, target_unavailable, target_invalid,
 *          unsupported, rate_limited, unavailable, bad
 * </pre>
 *
 * Neither the sender nor the player is ever a field: the server takes the sender from the network
 * engine, which authenticates it. Every message is decoded with fixed limits, its size first, and
 * nothing in it is trusted.
 */
public final class ServiceWire {
	/** Format tag. */
	public static final String V1 = "s1";
	/** Largest request, bytes. */
	public static final int MAX_REQUEST_BYTES = 128;
	/** Largest reply, bytes (within the engine's 4,096-byte message limit). */
	public static final int MAX_REPLY_BYTES = 4000;

	private ServiceWire() {
	}

	/** A request's operation. */
	public enum Operation {
		/** Read one page of the Status report. */
		STATUS("status"),
		/** Ask the owner for access. */
		ACCESS("access"),
		/** Ask the server's name, services and the asker's own access (M11.2): changes nothing. */
		INFO("info"),
		/** List the exposed control points and their state (M11.3). */
		CONTROLS("controls"),
		/** Carry out one control operation on an exposed point (M11.3). */
		CONTROL("control");

		private final String wire;

		Operation(String wire) {
			this.wire = wire;
		}

		/** @return its wire name */
		public String wire() {
			return wire;
		}

		static Optional<Operation> of(String s) {
			for (Operation o : values()) {
				if (o.wire.equals(s)) {
					return Optional.of(o);
				}
			}
			return Optional.empty();
		}
	}

	/** A reply's code. */
	public enum Code {
		OK, GRANTED, PENDING, FULL, DENIED, BAD, UNAVAILABLE,
		/** M11.3: the point is not (or no longer) exposed. */
		NOT_EXPOSED,
		/** M11.3: the target cannot be reached now (unloaded). */
		TARGET_UNAVAILABLE,
		/** M11.3: the target is gone, replaced, moved out of scope or no longer the owner's. */
		TARGET_INVALID,
		/** M11.3: the value is not one the capability accepts, or the device cannot do it. */
		UNSUPPORTED,
		/** M11.3: too many control operations: try again shortly. */
		RATE_LIMITED;

		/** @return its wire name */
		public String wire() {
			return name().toLowerCase(Locale.ROOT);
		}

		static Optional<Code> of(String s) {
			for (Code c : values()) {
				if (c.wire().equals(s)) {
					return Optional.of(c);
				}
			}
			return Optional.empty();
		}
	}

	/**
	 * A valid request.
	 *
	 * @param id        its id (echoed in the reply)
	 * @param operation what it asks
	 * @param page      the page (STATUS), 0 otherwise
	 */
	public record Request(UUID id, Operation operation, int page, Optional<UUID> point, String value) {
		/** A request without a control argument. */
		public Request(UUID id, Operation operation, int page) {
			this(id, operation, page, Optional.empty(), "");
		}
	}

	/** Whether a control point can be used now (as the server saw it when it answered). */
	public enum Availability {
		AVAILABLE('a'), UNAVAILABLE('u'), INVALID('x');

		private final char code;

		Availability(char code) {
			this.code = code;
		}

		static Optional<Availability> of(String s) {
			for (Availability a : values()) {
				if (s.length() == 1 && s.charAt(0) == a.code) {
					return Optional.of(a);
				}
			}
			return Optional.empty();
		}
	}

	/**
	 * One exposed control point, as a controls reply lists it.
	 *
	 * @param point        its id (what a control request names)
	 * @param capability   what may be done
	 * @param name         the device
	 * @param where        where it is
	 * @param state        its relevant state now ("" if unknown)
	 * @param availability whether it can be used now
	 */
	public record ControlState(UUID point, ControlCapability capability, String name, String where, String state, Availability availability) {
		public ControlState {
			name = ServiceText.cutBytes(ServiceText.clean(name, 24), 48);
			where = ServiceText.cutBytes(ServiceText.clean(where, 20), 24);
			state = ServiceText.cutBytes(ServiceText.clean(state, 32), 48);
		}
	}

	/** Longest control value, characters. */
	public static final int MAX_VALUE = 24;

	/**
	 * A request as decoded.
	 *
	 * @param id      its id, if readable (no reply can be matched without it)
	 * @param request the request, if valid
	 * @param problem why it is not valid ("" if it is)
	 */
	public record ParsedRequest(Optional<UUID> id, Optional<Request> request, String problem) {
	}

	/**
	 * A reply.
	 *
	 * @param id   the request it answers
	 * @param code the result
	 * @param body the rest ("" if none)
	 */
	public record Reply(UUID id, Code code, String body) {
	}

	/** What a laptop may learn of its own access (an info reply). */
	public enum Access {
		NONE, PENDING, VIEW, CONTROL;

		/** @return its wire name */
		public String wire() {
			return name().toLowerCase(Locale.ROOT);
		}

		static Optional<Access> of(String s) {
			for (Access a : values()) {
				if (a.wire().equals(s)) {
					return Optional.of(a);
				}
			}
			return Optional.empty();
		}
	}

	/**
	 * An info reply's content: nothing about other laptops and no configuration.
	 *
	 * @param name     the server's display name
	 * @param services the services it hosts, comma separated ("Status")
	 * @param access   the asking laptop's own access
	 */
	public record Info(String name, String services, Access access) {
		public Info {
			name = ServiceText.clean(name, StatusReport.MAX_TEXT);
			services = ServiceText.clean(services, StatusReport.MAX_TEXT);
		}
	}

	// ------------------------------------------------------------------ requests

	/**
	 * Encodes a request.
	 *
	 * @param id        its id
	 * @param operation what it asks
	 * @param page      the page (STATUS)
	 * @return the message
	 */
	public static String request(UUID id, Operation operation, int page) {
		return V1 + "\n" + id + "\n" + operation.wire() + (operation == Operation.STATUS ? "\n" + page : "");
	}

	/**
	 * Encodes a control request (M11.3): the point and the value only, never who asks or with what right.
	 *
	 * @param id    its id
	 * @param point the exposed point
	 * @param value the value
	 * @return the message
	 */
	public static String control(UUID id, UUID point, String value) {
		return V1 + "\n" + id + "\n" + Operation.CONTROL.wire() + "\n" + point + " " + value;
	}

	/**
	 * Decodes a request (untrusted).
	 *
	 * @param message the payload
	 * @return what it holds
	 */
	public static ParsedRequest parseRequest(String message) {
		if (ServiceText.bytes(message) > MAX_REQUEST_BYTES) {
			return new ParsedRequest(Optional.empty(), Optional.empty(), "too large");
		}
		String[] p = message.split("\n", -1);
		if (p.length < 3 || p.length > 4 || !p[0].equals(V1)) {
			return new ParsedRequest(p.length >= 2 && p[0].equals(V1) ? uuid(p[1]) : Optional.empty(), Optional.empty(), "malformed");
		}
		Optional<UUID> id = uuid(p[1]);
		if (id.isEmpty()) {
			return new ParsedRequest(Optional.empty(), Optional.empty(), "malformed");
		}
		Optional<Operation> op = Operation.of(p[2]);
		if (op.isEmpty()) {
			return new ParsedRequest(id, Optional.empty(), "unknown operation");
		}
		if (op.get() == Operation.CONTROL) {
			if (p.length != 4) {
				return new ParsedRequest(id, Optional.empty(), "malformed");
			}
			String[] a = p[3].split(" ", -1);
			Optional<UUID> point = a.length == 2 ? uuid(a[0]) : Optional.empty();
			if (point.isEmpty() || a[1].isEmpty() || a[1].length() > MAX_VALUE || !a[1].chars().allMatch(c -> c >= 'a' && c <= 'z' || c == '_')) {
				return new ParsedRequest(id, Optional.empty(), "malformed");
			}
			return new ParsedRequest(id, Optional.of(new Request(id.get(), Operation.CONTROL, 0, point, a[1])), "");
		}
		if (op.get() == Operation.STATUS) {
			if (p.length != 4) {
				return new ParsedRequest(id, Optional.empty(), "malformed");
			}
			int page = number(p[3], StatusReport.MAX_PAGES - 1);
			if (page < 0) {
				return new ParsedRequest(id, Optional.empty(), "no such page");
			}
			return new ParsedRequest(id, Optional.of(new Request(id.get(), Operation.STATUS, page)), "");
		}
		if (p.length != 3) {
			return new ParsedRequest(id, Optional.empty(), "malformed");
		}
		return new ParsedRequest(id, Optional.of(new Request(id.get(), op.get(), 0)), "");
	}

	// ------------------------------------------------------------------ replies

	/**
	 * Encodes a reply without a status page.
	 *
	 * @param id     the request
	 * @param code   the result
	 * @param reason a short text (cleaned and cut), or ""
	 * @return the message
	 */
	public static String reply(UUID id, Code code, String reason) {
		String r = ServiceText.clean(reason, StatusReport.MAX_TEXT);
		return V1 + "\n" + id + "\n" + code.wire() + (r.isEmpty() ? "" : "\n" + r);
	}

	/**
	 * Encodes a status page reply. It always fits {@link #MAX_REPLY_BYTES}: every field of a page is
	 * already cut to {@link ServiceText#MAX_FIELD_BYTES}, and a page holds a bounded number of them.
	 *
	 * @param id   the request
	 * @param page the page
	 * @return the message
	 */
	public static String status(UUID id, StatusReport.Page page) {
		StringBuilder b = new StringBuilder(V1).append('\n').append(id).append('\n').append(Code.OK.wire()).append('\n');
		b.append(page.page()).append('\t').append(page.pages()).append('\t').append(page.tick()).append('\t').append(page.deviceTotal())
				.append('\t').append(page.moreProblems());
		for (StatusReport.Field f : page.summary()) {
			b.append("\nh\t").append(f.tone().code()).append('\t').append(f.key()).append('\t').append(f.value());
		}
		for (String p : page.problems()) {
			b.append("\np\t").append(p);
		}
		for (StatusReport.DeviceLine d : page.devices()) {
			b.append("\nd\t").append(d.tone().code()).append('\t').append(d.name()).append('\t').append(d.where()).append('\t').append(d.state());
		}
		String out = b.toString();
		if (ServiceText.bytes(out) > MAX_REPLY_BYTES) {
			throw new IllegalStateException("status page over the reply limit"); // cannot happen within the report's limits
		}
		return out;
	}

	/**
	 * Encodes an info reply.
	 *
	 * @param id   the request
	 * @param info what to tell
	 * @return the message
	 */
	public static String info(UUID id, Info info) {
		return V1 + "\n" + id + "\n" + Code.OK.wire() + "\n" + info.name() + "\t" + info.services() + "\t" + info.access().wire();
	}

	/**
	 * Encodes a controls reply. At most {@link ControlPoint#MAX_POINTS} points, each field cut to its
	 * byte bound, so it always fits {@link #MAX_REPLY_BYTES}.
	 *
	 * @param id     the request
	 * @param points the points
	 * @return the message
	 */
	public static String controls(UUID id, java.util.List<ControlState> points) {
		StringBuilder b = new StringBuilder(V1).append('\n').append(id).append('\n').append(Code.OK.wire()).append('\n').append(points.size());
		for (ControlState c : points.subList(0, Math.min(points.size(), ControlPoint.MAX_POINTS))) {
			b.append("\nc\t").append(c.point()).append('\t').append(c.capability().wireWithOptions()).append('\t').append(c.name()).append('\t').append(c.where())
					.append('\t').append(c.state()).append('\t').append(c.availability().code);
		}
		String out = b.toString();
		if (ServiceText.bytes(out) > MAX_REPLY_BYTES) {
			throw new IllegalStateException("controls reply over the reply limit"); // cannot happen within the bounds above
		}
		return out;
	}

	/**
	 * Decodes the body of an OK controls reply (untrusted).
	 *
	 * @param body the reply's body
	 * @return the points, or empty if anything is malformed
	 */
	public static Optional<java.util.List<ControlState>> parseControls(String body) {
		String[] lines = body.split("\n", -1);
		int count = number(lines[0], ControlPoint.MAX_POINTS);
		if (count < 0 || lines.length != count + 1) {
			return Optional.empty();
		}
		java.util.List<ControlState> out = new java.util.ArrayList<>();
		for (int i = 1; i < lines.length; i++) {
			String[] f = lines[i].split("\t", -1);
			if (f.length != 7 || !f[0].equals("c")) {
				return Optional.empty();
			}
			for (int k = 0; k < f.length; k++) {
				if (k != 2 && !ServiceText.valid(f[k])) { // the capability has its own strict form, and a feature's is longer
					return Optional.empty();
				}
			}
			Optional<UUID> point = uuid(f[1]);
			Optional<ControlCapability> cap = ControlCapability.of(f[2]);
			Optional<Availability> av = Availability.of(f[6]);
			if (point.isEmpty() || cap.isEmpty() || av.isEmpty()) {
				return Optional.empty();
			}
			out.add(new ControlState(point.get(), cap.get(), f[3], f[4], f[5], av.get()));
		}
		return Optional.of(java.util.List.copyOf(out));
	}

	/**
	 * Decodes the body of an OK info reply (untrusted).
	 *
	 * @param body the reply's body
	 * @return the info, or empty if it is malformed
	 */
	public static Optional<Info> parseInfo(String body) {
		String[] f = body.split("\t", -1);
		if (f.length != 3 || !ServiceText.valid(f[0]) || !ServiceText.valid(f[1]) || f[0].contains("\n") || f[1].contains("\n")) {
			return Optional.empty();
		}
		return Access.of(f[2]).map(a -> new Info(f[0], f[1], a));
	}

	/**
	 * Decodes a reply (untrusted).
	 *
	 * @param message the payload
	 * @return the reply, or empty if it is malformed
	 */
	public static Optional<Reply> parseReply(String message) {
		if (ServiceText.bytes(message) > MAX_REPLY_BYTES) {
			return Optional.empty();
		}
		String[] p = message.split("\n", 4);
		if (p.length < 3 || !p[0].equals(V1)) {
			return Optional.empty();
		}
		Optional<UUID> id = uuid(p[1]);
		Optional<Code> code = Code.of(p[2]);
		if (id.isEmpty() || code.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new Reply(id.get(), code.get(), p.length == 4 ? p[3] : ""));
	}

	/**
	 * Decodes the body of an OK status reply (untrusted): every line and field is checked.
	 *
	 * @param body the reply's body
	 * @return the page, or empty if anything is malformed
	 */
	public static Optional<StatusReport.Page> parseStatus(String body) {
		String[] lines = body.split("\n", -1);
		if (lines.length > 1 + Math.max(StatusReport.MAX_SUMMARY + StatusReport.MAX_PROBLEMS, StatusReport.PER_PAGE)) {
			return Optional.empty();
		}
		String[] head = lines[0].split("\t", -1);
		if (head.length != 5) {
			return Optional.empty();
		}
		int page = number(head[0], StatusReport.MAX_PAGES - 1);
		int pages = number(head[1], StatusReport.MAX_PAGES);
		long tick;
		try {
			tick = Long.parseLong(head[2]);
		} catch (NumberFormatException e) {
			return Optional.empty();
		}
		int total = number(head[3], Integer.MAX_VALUE - 1);
		int more = number(head[4], Integer.MAX_VALUE - 1);
		if (page < 0 || pages < 1 || page >= pages || total < 0 || more < 0) {
			return Optional.empty();
		}
		List<StatusReport.Field> summary = new ArrayList<>();
		List<String> problems = new ArrayList<>();
		List<StatusReport.DeviceLine> devices = new ArrayList<>();
		for (int i = 1; i < lines.length; i++) {
			String[] f = lines[i].split("\t", -1);
			for (String s : f) {
				if (!ServiceText.valid(s)) {
					return Optional.empty();
				}
			}
			switch (f[0]) {
				case "h" -> {
					if (f.length != 4 || page != 0 || summary.size() >= StatusReport.MAX_SUMMARY) {
						return Optional.empty();
					}
					Optional<StatusReport.Tone> tone = StatusReport.Tone.of(f[1]);
					if (tone.isEmpty()) {
						return Optional.empty();
					}
					summary.add(new StatusReport.Field(f[2], f[3], tone.get()));
				}
				case "p" -> {
					if (f.length != 2 || page != 0 || problems.size() >= StatusReport.MAX_PROBLEMS) {
						return Optional.empty();
					}
					problems.add(f[1]);
				}
				case "d" -> {
					if (f.length != 5 || page == 0 || devices.size() >= StatusReport.PER_PAGE) {
						return Optional.empty();
					}
					Optional<StatusReport.Tone> tone = StatusReport.Tone.of(f[1]);
					if (tone.isEmpty()) {
						return Optional.empty();
					}
					devices.add(new StatusReport.DeviceLine(f[2], f[3], f[4], tone.get()));
				}
				default -> {
					return Optional.empty();
				}
			}
		}
		return Optional.of(new StatusReport.Page(page, pages, tick, total, more, summary, problems, devices));
	}

	// ------------------------------------------------------------------ helpers

	/** A decimal number 0..max written canonically, or -1. */
	private static int number(String s, int max) {
		if (s.isEmpty() || s.length() > 10 || (s.length() > 1 && s.charAt(0) == '0')) {
			return -1;
		}
		for (int i = 0; i < s.length(); i++) {
			if (s.charAt(i) < '0' || s.charAt(i) > '9') {
				return -1;
			}
		}
		long v = Long.parseLong(s);
		return v > max ? -1 : (int) v;
	}

	private static Optional<UUID> uuid(String s) {
		try {
			UUID u = UUID.fromString(s);
			return u.toString().equals(s) ? Optional.of(u) : Optional.empty();
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}
}
