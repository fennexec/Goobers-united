package dev.malady.device;

import dev.malady.Malady;
import dev.malady.body.Bodies;
import dev.malady.body.Body;
import dev.malady.body.BodyStat;
import dev.malady.body.Vitals;
import dev.malady.injury.Injury;
import dev.malady.injury.Trauma;
import dev.malady.needs.Condition;
import dev.malady.treatment.Treatment;
import dev.malady.wear.Wearing;
import dev.nextech.api.device.DeviceInfo;
import dev.nextech.api.device.DeviceLocation;
import dev.nextech.api.id.NamespacedId;
import dev.nextech.api.laptop.AppContext;
import dev.nextech.api.laptop.AppPage;
import dev.nextech.api.laptop.AppPage.Button;
import dev.nextech.api.laptop.AppPage.Text;
import dev.nextech.api.laptop.AppPage.Tone;
import dev.nextech.api.laptop.LaptopApp;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** The laptop's Health app: one's own body, the patients at one's monitors, the climate of the rooms, and the supplies. */
public final class HealthApp implements LaptopApp {
	public static final NamespacedId ID = NamespacedId.of(Malady.ID, "health");
	private static final List<String> TABS = List.of("Me", "Patients", "Rooms", "Supplies");
	private static final int MOST_DEVICES = 24;
	private static final int MOST_VENTS = 16;

	private static MinecraftServer server;

	/** For the players and levels, which NexTech's API does not know. */
	public static void register() {
		ServerLifecycleEvents.SERVER_STARTING.register(starting -> server = starting);
		ServerLifecycleEvents.SERVER_STOPPED.register(stopped -> server = null);
	}

	@Override
	public NamespacedId id() {
		return ID;
	}

	@Override
	public String title() {
		return "Health";
	}

	@Override
	public String icon() {
		return "malady:app/health";
	}

	@Override
	public String notifications() {
		return "critical patients and warm fridges";
	}

	@Override
	public AppPage page(AppContext context) {
		String tab = tab(context);
		AppPage.Builder page = AppPage.builder("Health");
		page.line(List.of(new Text(tab, Tone.HEADING)), TABS.stream().map(each -> new Button(each, "tab:" + each, !each.equals(tab))).toList());
		page.gap();
		switch (tab) {
			case "Patients" -> patients(context, page);
			case "Rooms" -> rooms(context, page);
			case "Supplies" -> supplies(context, page);
			default -> {
				ServerPlayer me = server == null ? null : server.getPlayerList().getPlayer(context.player());
				if (me != null) {
					body(page, me, true);
				}
			}
		}
		return page.build();
	}

	private static String tab(AppContext context) {
		return TABS.contains(context.state()) ? context.state() : TABS.getFirst();
	}

	@Override
	public void press(AppContext context, String action, Map<String, String> fields) {
		String what = action.substring(0, action.indexOf(':'));
		String which = action.substring(what.length() + 1);
		if (what.equals("tab")) {
			context.state(which);
			return;
		}
		for (DeviceInfo info : context.devices()) {
			if (info.id().toString().equals(which) && context.mayChange(info.id()) && find(info) instanceof DeviceBlockEntity device) {
				if (what.equals("power")) {
					device.setEnabled(!device.isEnabled());
					context.message("Switched " + (device.isEnabled() ? "on" : "off"), true);
				} else if (what.equals("mode") && device instanceof CentralAir unit) {
					context.message(unit.set("mode", CentralAir.MODES.get((CentralAir.MODES.indexOf(unit.mode()) + 1) % CentralAir.MODES.size())).text(), true);
				} else if (device instanceof Thermostat climate) {
					int next = Thermostat.LEVELS.indexOf(device.state("target")) + (what.equals("up") ? 1 : -1);
					if (next >= 0 && next < Thermostat.LEVELS.size()) {
						device.set("target", Thermostat.LEVELS.get(next));
						context.message("Target " + degrees(climate.target()), true);
					}
				} else if (device instanceof PatientMonitor monitor) {
					context.message(monitor.set("sound", monitor.sounds() ? "off" : "on").text(), true);
				}
				return;
			}
		}
		context.message("That device is not loaded", false); // it can unload or be broken at any time
	}

	// ------------------------------------------------------------------ a body

	private static void body(AppPage.Builder page, Player player, boolean needs) {
		Vitals vitals = Vitals.of(player);
		Body body = Bodies.get(player);
		if (!Wearing.measured(player)) {
			page.text("Put on a charged smart watch to see your vital signs", Tone.DIM);
		} else {
			page.line(List.of(new Text("State ", Tone.DIM), new Text(vitals.state().id(), tone(vitals.state())),
					new Text("   Pulse ", Tone.DIM), new Text(vitals.pulse() + "", vitals.pulse() > 125 || vitals.pulse() < 50 ? Tone.BAD : vitals.pulse() > 100 ? Tone.WARN : Tone.GOOD),
					new Text("   Oxygen ", Tone.DIM), new Text(vitals.oxygen() + "%", vitals.oxygen() < 88 ? Tone.BAD : vitals.oxygen() < 94 ? Tone.WARN : Tone.GOOD)), List.of());
			page.value("Temperature", degrees(vitals.temperature()), vitals.temperature() < 33 || vitals.temperature() > 40 ? Tone.BAD
					: vitals.temperature() < 36 || vitals.temperature() > 38 ? Tone.WARN : Tone.GOOD);
			bar(page, "Blood", vitals.blood(), 80, 55);
			bar(page, "Vitality", vitals.vitality(), 60, 25);
		}
		if (needs) {
			bar(page, "Water", body.get(BodyStat.HYDRATION), 50, 25);
			bar(page, "Food", body.get(BodyStat.NUTRITION), 50, 25);
			bar(page, "Rested", 100 - body.get(BodyStat.FATIGUE), 40, 20);
			diet(page, body);
		}
		List<Injury> injuries = Trauma.injuries(player).list();
		if (injuries.isEmpty()) {
			page.text("No injuries", Tone.DIM);
		}
		for (Injury injury : injuries.subList(0, Math.min(12, injuries.size()))) {
			Treatment next = next(injury);
			page.line(List.of(new Text(word("malady.part." + injury.part().getSerializedName()) + ": ", Tone.DIM),
					new Text(injury.title().getString(), injury.infected() || injury.flow() > 5 ? Tone.BAD : Tone.WARN),
					new Text(injury.infected() ? " infected" : "", Tone.BAD),
					new Text(next == null ? "  heals with time" : "  do: " + word("malady.treat." + next.id()), next == null ? Tone.DIM : Tone.ACCENT)), List.of());
		}
	}

	private static void diet(AppPage.Builder page, Body body) {
		List<String> low = new ArrayList<>();
		for (Condition condition : List.of(Condition.LOW_PROTEIN, Condition.LOW_VITAMINS, Condition.LOW_CARBOHYDRATES)) {
			if (condition.severity(body) > 0) {
				low.add(condition.id().substring(4));
			}
		}
		page.value("Diet", low.isEmpty() ? "balanced enough" : "low on " + String.join(", ", low), low.isEmpty() ? Tone.GOOD : Tone.WARN);
	}

	/** What would help most, or null. */
	private static Treatment next(Injury injury) {
		if (injury.type().organ() != null) {
			return dev.malady.treatment.Advice.inside(injury, treatment -> true);
		}
		return Arrays.stream(Treatment.values()).filter(treatment -> treatment.applies(injury))
				.filter(treatment -> treatment != Treatment.UNDRESS || injury.care().dirty()).findFirst().orElse(null);
	}

	private static String word(String key) {
		return Component.translatable(key).getString();
	}

	private static Tone tone(Vitals.State state) {
		return switch (state) {
			case STABLE -> Tone.GOOD;
			case WEAK -> Tone.WARN;
			case CRITICAL -> Tone.BAD;
		};
	}

	private static void bar(AppPage.Builder page, String name, float percent, float low, float bad) {
		int full = Math.round(percent / 10);
		page.line(List.of(new Text(name + " ", Tone.DIM), new Text("|".repeat(2 * full), percent < bad ? Tone.BAD : percent < low ? Tone.WARN : Tone.GOOD),
				new Text("|".repeat(2 * (10 - full)), Tone.DIM), new Text(" " + Math.round(percent) + "%", Tone.TEXT)), List.of());
	}

	/** The server does not know which unit a player reads. */
	private static String degrees(float celsius) {
		return String.format(Locale.ROOT, "%.1f °C / %.0f °F", celsius, celsius * 1.8f + 32);
	}

	// ------------------------------------------------------------------ devices

	private static DeviceBlockEntity find(DeviceInfo info) {
		DeviceLocation at = info.location();
		ServerLevel level = server == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(at.dimension().toString())));
		BlockPos pos = new BlockPos(at.x(), at.y(), at.z());
		return level != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof DeviceBlockEntity device ? device : null;
	}

	/** Calls something with each loaded device of a kind, the nearest first; says so if there are none. */
	private static <T> void each(AppContext context, AppPage.Builder page, Class<T> kind, Predicate<T> which, String none, BiConsumer<DeviceInfo, T> show) {
		List<DeviceInfo> found = context.devices().stream().filter(info -> info.typeId().namespace().equals(Malady.ID) && kind.isInstance(find(info)) && which.test(kind.cast(find(info))))
				.limit(MOST_DEVICES).toList();
		if (found.isEmpty()) {
			page.text(none, Tone.DIM);
		}
		found.forEach(info -> show.accept(info, kind.cast(find(info))));
	}

	private static String where(DeviceInfo info) {
		return info.location().x() + " " + info.location().y() + " " + info.location().z();
	}

	private static Button power(AppContext context, DeviceInfo info, DeviceBlockEntity device) {
		return new Button(device.isEnabled() ? "Off" : "On", "power:" + info.id(), context.mayChange(info.id()));
	}

	private static void patients(AppContext context, AppPage.Builder page) {
		each(context, page, PatientMonitor.class, monitor -> true, "No patient monitor of yours near this laptop", (info, monitor) -> {
			Player patient = monitor.patient();
			page.line(List.of(new Text(patient == null ? "Monitor" : patient.getScoreboardName(), Tone.ACCENT), new Text("  at " + where(info), Tone.DIM)),
					List.of(new Button(monitor.sounds() ? "Mute" : "Sound", "sound:" + info.id(), context.mayChange(info.id()))));
			if (patient == null) {
				page.text(monitor.status(), Tone.DIM);
			} else {
				body(page, patient, false);
			}
			page.gap();
		});
	}

	private static void rooms(AppContext context, AppPage.Builder page) {
		each(context, page, DeviceBlockEntity.class, device -> device instanceof Thermostat, "No heater or air conditioner of yours near this laptop", (info, device) -> {
			boolean may = context.mayChange(info.id());
			int level = Thermostat.LEVELS.indexOf(device.state("target"));
			List<Button> buttons = new ArrayList<>();
			if (device instanceof CentralAir unit) {
				buttons.add(new Button(unit.mode(), "mode:" + info.id(), may));
			}
			buttons.add(new Button("-", "down:" + info.id(), may && level > 0));
			buttons.add(new Button("+", "up:" + info.id(), may && level < Thermostat.LEVELS.size() - 1));
			buttons.add(power(context, info, device));
			page.line(List.of(new Text(device instanceof CentralAir ? "Central air" : device instanceof ClimateDevice climate && climate.cools() ? "Air conditioner" : "Heater", Tone.ACCENT),
					new Text("  at " + where(info), Tone.DIM)), buttons);
			if (device instanceof CentralAir unit) {
				central(page, unit);
			} else if (device instanceof ClimateDevice climate) {
				room(page, climate);
			}
			page.gap();
		});
	}

	private static void room(AppPage.Builder page, ClimateDevice device) {
		String status = device.status();
		if (device.isEnabled() && device.supply() != ClimateDevice.Supply.ON) {
			page.text(status, Tone.WARN);
		}
		boolean trouble = status.equals("NO POWER") || !device.closed();
		page.line(List.of(new Text("Room ", Tone.DIM), new Text(degrees(device.air()), Tone.TEXT), new Text("  target ", Tone.DIM), new Text(device.target() + " °C", Tone.TEXT),
				new Text(!device.isEnabled() ? "  off" : status.equals("NO POWER") ? "  no power" : !device.closed() ? "  room not closed" : "", trouble ? Tone.WARN : Tone.DIM)), List.of());
	}

	/** Each vent by itself: that is how one finds the room with the open door. */
	private static void central(AppPage.Builder page, CentralAir unit) {
		String status = unit.status();
		page.text(status, status.equals("NO POWER") ? Tone.BAD : unit.isEnabled() && unit.vents() == 0 ? Tone.WARN : Tone.TEXT);
		DuctNetwork network = unit.network();
		List<AirVentEntity> vents = network.vents();
		if (!network.coolers().isEmpty()) {
			page.text("  " + network.coolers().size() + (network.coolers().size() == 1 ? " air conditioner" : " air conditioners") + " on its ducts", Tone.DIM);
		}
		for (AirVentEntity vent : vents.subList(0, Math.min(MOST_VENTS, vents.size()))) {
			BlockPos at = vent.getBlockPos();
			boolean leaks = vent.open() && vent.room() == null;
			page.line(List.of(new Text("  Vent at " + at.getX() + " " + at.getY() + " " + at.getZ() + "  ", Tone.DIM), new Text(degrees(vent.air()), Tone.TEXT),
					new Text(leaks ? "  room not closed" : vent.open() ? "" : "  vent closed", leaks ? Tone.WARN : Tone.DIM)), List.of());
		}
	}

	private static void supplies(AppContext context, AppPage.Builder page) {
		each(context, page, DeviceBlockEntity.class, device -> !(device instanceof Thermostat || device instanceof PatientMonitor),
				"No medical devices of yours near this laptop", (info, device) -> {
			String status = device.status();
			page.line(List.of(new Text(device.getBlockState().getBlock().getName().getString(), Tone.ACCENT), new Text("  at " + where(info), Tone.DIM)), List.of(power(context, info, device)));
			page.text(status, status.equals("NO POWER") ? Tone.BAD : device.isEnabled() ? Tone.TEXT : Tone.DIM);
			if (device instanceof MedicalFridge fridge) {
				Map<String, Integer> stock = new LinkedHashMap<>();
				for (ItemStack stack : fridge.items()) {
					if (!stack.isEmpty()) {
						stock.merge(stack.getHoverName().getString(), stack.getCount(), Integer::sum);
					}
				}
				stock.forEach((name, count) -> page.value("  " + name, "x" + count, Tone.TEXT));
			}
			page.gap();
		});
	}
}
