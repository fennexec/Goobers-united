package com.example.moodlamp;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.capability.NexTechCapabilities;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.feature.DeviceFeatures;
import dev.nextech.api.feature.FeatureResult;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import dev.nextech.api.laptop.LaptopApp;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A laptop app: the player's lamps, with buttons. Only a page and what its buttons do; it keeps nothing itself. */
public final class LampsApp implements LaptopApp {
	public static final NamespacedId ID = NamespacedId.of(MoodLamp.ID, "lamps");
	private static final List<String> COLOURS = List.of("white", "red", "green", "blue");

	@Override
	public NamespacedId id() {
		return ID;
	}

	@Override
	public String title() {
		return "Lamps";
	}

	@Override
	public String icon() {
		return "moodlamp:app/lamps";
	}

	@Override
	public String notifications() {
		return "lamps without power";
	}

	@Override
	public AppPage page(AppContext context) {
		AppPage.Builder page = AppPage.builder("Lamps");
		List<DeviceInfo> lamps = lamps(context);
		if (lamps.isEmpty()) {
			return page.text("No lamps of yours near this laptop", AppPage.Tone.DIM).build();
		}
		page.text(lamps.size() + (lamps.size() == 1 ? " lamp" : " lamps"), AppPage.Tone.HEADING,
				new AppPage.Button("All on", "all:on"), new AppPage.Button("All off", "all:off"));
		for (DeviceInfo lamp : lamps) {
			String where = lamp.location().x() + " " + lamp.location().y() + " " + lamp.location().z();
			Optional<DeviceFeatures> features = features(lamp.id());
			if (features.isEmpty()) {
				page.value(where, "not loaded", AppPage.Tone.DIM);
				continue;
			}
			boolean on = features.get().state("power").equals("on");
			boolean lit = features.get().state("light").equals("lit");
			boolean may = context.mayChange(lamp.id());
			page.value(where, !on ? "off" : lit ? features.get().state("colour") : "no power",
					!on ? AppPage.Tone.DIM : lit ? AppPage.Tone.GOOD : AppPage.Tone.WARN,
					new AppPage.Button("Colour", "colour:" + lamp.id(), may), new AppPage.Button(on ? "Off" : "On", (on ? "off:" : "on:") + lamp.id(), may));
		}
		return page.build();
	}

	@Override
	public void press(AppContext context, String action, Map<String, String> fields) {
		String what = action.substring(0, action.indexOf(':'));
		String which = action.substring(what.length() + 1);
		if (what.equals("all")) {
			long done = lamps(context).stream().filter(d -> context.mayChange(d.id())).map(d -> features(d.id())).flatMap(Optional::stream)
					.filter(f -> f.set("power", which).done()).count();
			context.message(done + " switched " + which, true);
			return;
		}
		DeviceFeatures lamp = features(DeviceId.parse(which)).orElse(null);
		if (lamp == null) { // it can unload or be broken at any time
			context.message("That lamp is not loaded", false);
			return;
		}
		FeatureResult result = what.equals("colour")
				? lamp.set("colour", COLOURS.get((COLOURS.indexOf(lamp.state("colour")) + 1) % COLOURS.size())) : lamp.set("power", what);
		context.message(result.text(), result.done());
	}

	private static List<DeviceInfo> lamps(AppContext context) {
		return context.devices().stream().filter(d -> d.typeId().equals(MoodLampPlugin.LAMP.id())).toList();
	}

	/** A loaded device's features. */
	private static Optional<DeviceFeatures> features(DeviceId id) {
		return NexTechApi.get().devices().flatMap(d -> d.capability(id, NexTechCapabilities.FEATURES));
	}
}
