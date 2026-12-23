package dev.nextech.api.machine;

/**
 * A device that can be switched on and off and says what it is doing (capability
 * {@link dev.nextech.api.capability.NexTechCapabilities#MACHINE}).
 *
 * <p>Declaring and exposing it is all a device needs to be managed like NexTech's own machines: its page in the
 * laptop's Devices app has the switch and the redstone setting, automations can switch it, and a server can offer it
 * to other laptops. Who may do so is checked before these methods are called.
 *
 * <p>Called on the server thread. A machine that is off keeps what it holds and requests no energy.
 */
public interface Machine {
	/** @return whether it may run */
	boolean isEnabled();

	/**
	 * Switches it on or off; must survive a restart.
	 *
	 * @param enabled whether it may run
	 * @return whether that changed anything
	 */
	boolean setEnabled(boolean enabled);

	/** @return what its redstone input does */
	RedstoneMode redstone();

	/**
	 * Sets what its redstone input does; the current input applies at once.
	 *
	 * @param mode the mode
	 * @return whether that changed anything
	 */
	boolean setRedstone(RedstoneMode mode);

	/** @return what it is doing, a few words for a player, such as "smelting Raw Iron, 40%" */
	String status();
}
