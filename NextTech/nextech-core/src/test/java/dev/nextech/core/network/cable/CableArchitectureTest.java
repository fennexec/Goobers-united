package dev.nextech.core.network.cable;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Source checks: the cable code is pure Java, reads the world only through the metered view and
 * the engine only through the metered reads, and only {@link EngineCableLinks} knows the engine.
 */
final class CableArchitectureTest {
	private static final Path DIR = Path.of("src/main/java/dev/nextech/core/network/cable");

	private static String source(String name) throws IOException {
		return Files.readString(DIR.resolve(name + ".java"));
	}

	private static List<Path> sources() throws IOException {
		try (Stream<Path> files = Files.list(DIR)) {
			return files.filter(p -> p.toString().endsWith(".java")).sorted().toList();
		}
	}

	@Test
	void noMinecraftFabricOrOtherLibraries() throws IOException {
		Pattern foreign = Pattern.compile("^import (?!java\\.|dev\\.nextech\\.)", Pattern.MULTILINE);
		for (Path file : sources()) {
			assertFalse(foreign.matcher(Files.readString(file)).find(), file + " imports outside java.* and NexTech");
		}
	}

	@Test
	void algorithmsNeverHoldTheRawWorld() throws IOException {
		for (String name : List.of("CableTracer", "CableEditor", "CableWalk", "CableProbe", "CableReconciler")) {
			String src = source(name);
			assertFalse(Pattern.compile("\\bCableWorld\\s+\\w+\\s*[;,)=]").matcher(src).find()
					&& !name.equals("CableReconciler"), name + " holds a CableWorld");
			assertFalse(Pattern.compile("\\bworld\\s*\\.").matcher(src).find(), name + " calls the raw world");
			assertFalse(src.contains("cellAt(") || src.contains("hostAt(") || src.contains("wiredInterfaceAt("),
					name + " calls a raw world method");
		}
		// the reconciler receives a world only to wrap it in its metered view
		String reconciler = source("CableReconciler");
		assertTrue(reconciler.contains("this.view = new CableView(world, meter);"));
		assertFalse(Pattern.compile("private final CableWorld").matcher(reconciler).find());
	}

	@Test
	void engineReadsGoThroughTheMeter() throws IOException {
		String tracer = source("CableTracer");
		assertFalse(tracer.contains("CableLinkOps"), "the tracer reads the engine only through MeteredLinks");
		String reconciler = source("CableReconciler");
		for (String read : List.of("ops.linkOf(", "ops.registered(", "ops.isWired(", "ops.linkEnabled(")) {
			assertFalse(reconciler.contains(read), "reconciler reads the engine unmetered: " + read);
		}
	}

	@Test
	void onlyTheAdapterKnowsTheEngine() throws IOException {
		for (Path file : sources()) {
			if (file.getFileName().toString().equals("EngineCableLinks.java")) {
				continue;
			}
			assertFalse(Files.readString(file).contains("NetworkEngine"), file + " uses the engine directly");
		}
	}

	@Test
	void cablesHaveNoDeviceIdentity() throws IOException {
		for (Path file : sources()) {
			String src = Files.readString(file);
			assertFalse(src.contains("DeviceRegistry") || src.contains("DeviceRecord") || src.contains(".register("),
					file + " gives cables device identity");
		}
	}
}
