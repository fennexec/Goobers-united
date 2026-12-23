package dev.nextech.mod.laptop;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The laptop applications, in tab order. NexTech registers its own at start; another mod can add
 * one with {@link #register} during its initialisation (the laptop shows it as a tab, and its
 * screen needs no client code).
 */
public final class LaptopApps {
	private static final List<LaptopApp> APPS = new ArrayList<>();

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

	/** Registers NexTech's own apps (once). */
	public static synchronized void registerBuiltins() {
		if (find(PowerMonitorApp.ID).isEmpty()) {
			register(new PowerMonitorApp());
			register(new NetworkConfigApp());
			register(new DeviceManagerApp());
			register(new RedstoneAutomationApp());
			register(new EnergyApp());
			register(new ServicesApp());
			register(new SettingsApp());
		}
	}
}
