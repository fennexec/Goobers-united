package dev.nextech.mod.laptop;

import dev.nextech.mod.laptop.notify.NotificationSources;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The laptop applications, in tab order. NexTech registers its own at start; another mod can add
 * one with {@link #register} during its initialisation (the laptop shows it as a tab, and its
 * screen needs no client code).
 */
public final class LaptopApps {
	/** Most apps of other mods: what the launcher and the laptop's messages have room for. */
	public static final int MAX_ADDON_APPS = 20;

	private static final List<LaptopApp> APPS = new ArrayList<>();
	private static final List<AddonApp> ADDONS = new ArrayList<>();

	private LaptopApps() {
	}

	/**
	 * Adds an app.
	 *
	 * @param app the app
	 * @throws IllegalArgumentException if its id is taken
	 */
	public static synchronized void register(LaptopApp app) {
		if (find(app.id()).isPresent()) {
			throw new IllegalArgumentException("Laptop app id already used: " + app.id());
		}
		APPS.add(app);
	}

	/** @return the apps, in tab order */
	public static synchronized List<LaptopApp> all() {
		return List.copyOf(APPS);
	}

	/**
	 * Finds an app.
	 *
	 * @param id its id
	 * @return the app
	 */
	public static synchronized Optional<LaptopApp> find(String id) {
		return APPS.stream().filter(a -> a.id().equals(id)).findFirst();
	}

	/**
	 * Keeps another mod's app for {@link #registerBuiltins}, which adds them after NexTech's own.
	 *
	 * @param app the app
	 * @throws IllegalArgumentException if its id is taken or there are too many
	 */
	public static synchronized void addon(AddonApp app) {
		if (ADDONS.stream().anyMatch(a -> a.id().equals(app.id()))) {
			throw new IllegalArgumentException("laptop app " + app.id() + " is already registered");
		}
		if (ADDONS.size() >= MAX_ADDON_APPS) {
			throw new IllegalArgumentException("laptop app " + app.id() + ": at most " + MAX_ADDON_APPS + " apps of other mods");
		}
		ADDONS.add(app);
	}

	/** Registers NexTech's own apps, then other mods' (once). */
	public static synchronized void registerBuiltins() {
		if (find(PowerMonitorApp.ID).isEmpty()) {
			register(new PowerMonitorApp());
			register(new NetworkConfigApp());
			register(new DeviceManagerApp());
			register(new RedstoneAutomationApp());
			register(new EnergyApp());
			register(new ServicesApp());
			register(new SettingsApp());
			for (AddonApp app : ADDONS) {
				register(app);
				if (!app.notifications().isEmpty()) {
					NotificationSources.register(new NotificationSources.Source(app.id(), app.title(), app.notifications()));
				}
			}
		}
	}
}
