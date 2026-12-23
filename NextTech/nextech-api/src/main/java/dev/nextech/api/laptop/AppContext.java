package dev.nextech.api.laptop;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.device.DeviceInfo;

import java.util.List;
import java.util.UUID;

/** Who uses a {@link LaptopApp} and where. Valid only during the call it was given to. NexTech implements it. */
public interface AppContext {
	/**
	 * The player at the laptop.
	 *
	 * @return their id
	 */
	UUID player();

	/**
	 * The player's name.
	 *
	 * @return the name
	 */
	String playerName();

	/**
	 * The laptop. It keeps its id when it is carried, so it is the key for what your mod stores about a laptop.
	 *
	 * @return its id
	 */
	DeviceId laptop();

	/**
	 * The devices the laptop's own apps show: those of its owner within 96 blocks, nearest first, itself included.
	 * Some may be unloaded.
	 *
	 * @return the devices
	 */
	List<DeviceInfo> devices();

	/**
	 * Whether the player may change a device: its owner or an operator. Ask before you change one.
	 *
	 * @param device the device
	 * @return whether they may
	 */
	boolean mayChange(DeviceId device);

	/**
	 * What this window remembers, in the app's own words: for example which device is open.
	 *
	 * @return the last {@link #state(String)}; "" in a new window
	 */
	String state();

	/**
	 * Remembers something until the window closes. Not saved.
	 *
	 * @param state the new state
	 */
	void state(String state);

	/**
	 * Shows a result at the bottom of the page until the next press.
	 *
	 * @param text the text
	 * @param good whether it worked (green) or not (red)
	 */
	void message(String text, boolean good);
}
