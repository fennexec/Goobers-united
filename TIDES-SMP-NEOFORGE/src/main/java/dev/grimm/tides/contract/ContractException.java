package dev.grimm.tides.contract;

/** A contract rule refused an operation. The message is shown to the player. */
public class ContractException extends RuntimeException {
	public ContractException(String message) {
		super(message);
	}
}
