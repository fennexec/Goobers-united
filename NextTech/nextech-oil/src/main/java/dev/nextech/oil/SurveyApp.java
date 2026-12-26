package dev.nextech.oil;

import dev.nextech.api.NexTechApi;
import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import dev.nextech.api.laptop.LaptopApp;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The laptop app that shows what a surveyor found: a map with north above, and the fields in words. */
public final class SurveyApp implements LaptopApp {
	private static final int GROUND = 0x1B1E22;
	private static final int LINES = 0x24282D;
	private static final int[] OIL = {0x3A2A16, 0x5E4018, 0x8A5C1A, 0xBE7F1E, 0xFFA624};
	private static final int HERE = 0x40C8E8;
	private static final int JACK = 0xF2F4F7;

	@Override
	public NamespacedId id() {
		return NamespacedId.of(NexTechOil.ID, "survey");
	}

	@Override
	public String title() {
		return "Oil Survey";
	}

	@Override
	public String icon() {
		return "nextech_oil:app/survey";
	}

	@Override
	public AppPage page(AppContext context) {
		AppPage.Builder page = AppPage.builder("Oil Survey");
		List<DeviceInfo> surveyors = of(context, OilPlugin.SURVEYOR.id());
		if (surveyors.isEmpty()) {
			return page.text("No Oil Surveyor of yours near", AppPage.Tone.DIM).text("this laptop. Place one and give", AppPage.Tone.DIM)
					.text("it power, up to 96 blocks away.", AppPage.Tone.DIM).build();
		}
		DeviceInfo shown = surveyors.stream().filter(d -> d.id().toString().equals(context.state())).findFirst().orElse(surveyors.getFirst());
		Optional<Survey> survey = NexTechApi.get().devices().flatMap(d -> d.capability(shown.id(), OilPlugin.SURVEY));
		if (survey.isEmpty()) {
			page.text("The surveyor is not loaded", AppPage.Tone.DIM);
		} else if (survey.get().percent() < 100) {
			page.value("Surveying", survey.get().percent() + " %", AppPage.Tone.ACCENT);
			if (!survey.get().powered()) {
				page.text("It has no power", AppPage.Tone.WARN);
			}
		} else {
			found(page, survey.get());
			page.text("North is up, a square is 64 blocks", AppPage.Tone.DIM);
			page.picture(picture(survey.get(), of(context, OilPlugin.PUMPJACK.id())));
		}
		if (surveyors.size() > 1) {
			page.gap().heading("Surveyors");
			for (DeviceInfo d : surveyors) {
				page.text(d.location().x() + " " + d.location().z(), d == shown ? AppPage.Tone.ACCENT : AppPage.Tone.TEXT, new AppPage.Button("Show", "show:" + d.id(), d != shown));
			}
		}
		return page.build();
	}

	private static void found(AppPage.Builder page, Survey survey) {
		if (survey.finds().isEmpty()) {
			page.text("No oil in this area", AppPage.Tone.WARN).text("Take the surveyor " + 2 * Survey.RANGE, AppPage.Tone.DIM).text("blocks further.", AppPage.Tone.DIM);
			return;
		}
		for (Survey.Find find : survey.finds()) {
			int buckets = (int) (find.field().capacity() / 81_000);
			page.heading(find.field().size() < 0.12f ? "Small field" : find.field().size() < 0.45f ? "Field" : "Large field");
			page.text(Survey.way(survey.place(), find.best()), AppPage.Tone.TEXT);
			page.value("Best at", find.best().getX() + " " + find.best().getZ(), AppPage.Tone.ACCENT);
			page.value("Gives", String.format(Locale.ROOT, "%.0f mB/t", find.field().flow() * find.left() / 81), AppPage.Tone.TEXT);
			page.value("Strength", (int) Math.ceil(find.left() * 100) + " %", find.left() > 0.6 ? AppPage.Tone.GOOD : find.left() > 0.25 ? AppPage.Tone.WARN : AppPage.Tone.BAD);
			page.value("Held once", String.format(Locale.ROOT, "%,d buckets", buckets), AppPage.Tone.DIM);
			page.gap();
		}
	}

	private static AppPage.Picture picture(Survey survey, List<DeviceInfo> jacks) {
		List<Integer> pixels = new ArrayList<>(Survey.CELLS * Survey.CELLS);
		for (int i = 0; i < Survey.CELLS * Survey.CELLS; i++) {
			float richness = survey.map().get(i);
			boolean line = i % Survey.CELLS % 8 == 0 || i / Survey.CELLS % 8 == 0; // every 64 blocks
			pixels.add(richness > 0 ? OIL[Math.min(OIL.length - 1, (int) ((richness - 0.2f) / 0.8f * OIL.length))] : line ? LINES : GROUND);
		}
		for (DeviceInfo jack : jacks) {
			dot(pixels, survey.place(), jack.location().x(), jack.location().z(), JACK);
		}
		dot(pixels, survey.place(), survey.place().getX(), survey.place().getZ(), HERE);
		return new AppPage.Picture(Survey.CELLS, pixels);
	}

	private static void dot(List<Integer> pixels, BlockPos middle, int x, int z, int colour) {
		int column = Survey.CELLS / 2 + Math.round((float) (x - middle.getX()) / Survey.CELL);
		int row = Survey.CELLS / 2 + Math.round((float) (z - middle.getZ()) / Survey.CELL);
		if (column >= 0 && column < Survey.CELLS && row >= 0 && row < Survey.CELLS) {
			pixels.set(row * Survey.CELLS + column, colour);
		}
	}

	private static List<DeviceInfo> of(AppContext context, NamespacedId type) {
		return context.devices().stream().filter(d -> d.typeId().equals(type)).toList();
	}

	@Override
	public void press(AppContext context, String action, Map<String, String> fields) {
		context.state(DeviceId.parse(action.substring("show:".length())).toString());
	}
}
