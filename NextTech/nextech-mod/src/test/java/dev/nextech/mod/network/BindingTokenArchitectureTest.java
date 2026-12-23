package dev.nextech.mod.network;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Source-level checks of the M5.2 binding-token rules (docs/NETWORK_SYSTEM.md §17.8, plan rev 6 §5 test
 * "binding token 3" and risk R13). They read the source files, so a refactor that breaks a rule fails
 * here instead of silently weakening identity checks.
 */
class BindingTokenArchitectureTest {
	private static final Path MOD = Path.of("src/main/java/dev/nextech/mod");
	private static final Path CORE_NETWORK = Path.of("../nextech-core/src/main/java/dev/nextech/core/network");

	private static String read(Path p) throws IOException {
		return Files.readString(p);
	}

	private static String method(String source, String signature) {
		int start = source.indexOf(signature);
		assertTrue(start >= 0, "method not found: " + signature);
		int open = source.indexOf('{', start);
		int depth = 0;
		for (int i = open; i < source.length(); i++) {
			char c = source.charAt(i);
			if (c == '{') {
				depth++;
			} else if (c == '}' && --depth == 0) {
				return source.substring(open, i + 1);
			}
		}
		throw new AssertionError("unbalanced method " + signature);
	}

	/** R13: a binding starts only as live.put → bind (sets the token) → notifyLive, so an "absent" lookup can be trusted. */
	@Test
	void reconcileKeepsTheBindingOrder() throws IOException {
		for (String method : new String[] {"Optional<DeviceId> reconcile(", "void hold("}) { // a block; a laptop used in the hand
			String body = method(read(MOD.resolve("device/DeviceManager.java")), method);
			int put = body.indexOf("live.put(id, host)");
			int bind = body.indexOf("host.bind(");
			int notify = body.indexOf("notifyLive(id)");
			assertTrue(put >= 0 && bind > put && notify > bind, method + " must keep live.put → host.bind → notifyLive");
		}
		assertEquals(2, count(read(MOD.resolve("device/DeviceManager.java")), "host.bind("), "bind is called from reconcile and hold only");
	}

	/** The token is created in bind and cleared in unbind; the accessor cannot be overridden. */
	@Test
	void theTokenFollowsBindAndUnbind() throws IOException {
		String host = read(MOD.resolve("device/DeviceHostBlockEntity.java"));
		assertTrue(method(host, "void bind(").contains("this.binding = new HostBinding("));
		assertTrue(method(host, "void unbind(").contains("this.binding = null"));
		assertTrue(host.contains("\tfinal HostBinding binding()"), "package-private final accessor");
		assertTrue(host.contains("public CapabilityContainer capabilities()") && !host.contains("public final CapabilityContainer capabilities()"),
				"capabilities() stays public and overridable (D-R5-1 withdrawn)");
	}

	private static final Pattern READS_BINDING = Pattern.compile(
			"(\\.get\\(\\s*|capability\\([^,()]+,\\s*)NexTechCapabilities\\.(MESSAGE_RECEIVER|NETWORK_SENDER)");

	/** The installer's only binding source is DeviceManager.binding (the token), never a host's capabilities(). */
	@Test
	void theNetworkReadsBindingsThroughTheToken() throws IOException {
		String world = read(MOD.resolve("network/NetworkWorld.java"));
		assertTrue(world.contains("devices::binding"), "the installer is given DeviceManager::binding");
		List<String> offenders = new ArrayList<>();
		try (Stream<Path> files = Files.walk(MOD)) {
			for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
				String s = read(p);
				String name = p.getFileName().toString();
				boolean registrar = name.equals("NexTechServicesImpl.java") || name.equals("NexTechBuiltinPlugin.java");
				// Content may declare these capabilities (builder.add, DeviceType.capability); reading one is what is forbidden.
				if (!registrar && READS_BINDING.matcher(s).find()) {
					offenders.add(p + ": reads a receiver or sender outside the installer");
				}
				if (p.startsWith(MOD.resolve("network")) && s.contains(".capabilities()")) {
					offenders.add(p + ": calls capabilities() in the network package");
				}
			}
		}
		assertEquals(List.of(), offenders);
	}

	/** In core, every capabilities() call of the installer and index is made on a BindingToken. */
	@Test
	void coreReadsCapabilitiesOnlyFromBindingTokens() throws IOException {
		Pattern call = Pattern.compile("(\\w+)\\.capabilities\\(\\)");
		int calls = 0;
		for (String file : List.of("HandlerInstaller.java", "SenderIndex.java")) {
			String s = read(CORE_NETWORK.resolve(file));
			Matcher m = call.matcher(s);
			while (m.find()) {
				calls++;
				String receiver = m.group(1);
				assertTrue(Pattern.compile("BindingToken\\s+(\\w+\\s*,\\s*)*" + receiver + "\\b").matcher(s).find(),
						file + ": " + receiver + ".capabilities() is not called on a BindingToken");
			}
		}
		assertTrue(calls > 0, "the check found the calls it guards");
	}

	private static int count(String s, String needle) {
		int n = 0;
		for (int i = s.indexOf(needle); i >= 0; i = s.indexOf(needle, i + 1)) {
			n++;
		}
		return n;
	}
}
