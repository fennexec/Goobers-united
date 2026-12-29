package dev.grimm.tides.contract;

/**
 * A contract's lifecycle. "Accepted" has no state of its own: the contract becomes active the
 * moment the last participant accepts.
 */
public enum ContractStatus {
	PROPOSED, ACTIVE, FULFILLED, BROKEN, EXPIRED
}
