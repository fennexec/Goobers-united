package dev.nextech.api.network;

import dev.nextech.api.device.DeviceId;
import dev.nextech.api.id.NamespacedId;

import java.util.List;
import java.util.Objects;

/**
 * A device's access rules. A message is denied if any {@code DENY} rule matches; otherwise allowed if
 * any {@code ALLOW} rule matches; otherwise the default action decides. Rule order does not matter.
 *
 * @param defaultAction what happens when no rule matches
 * @param rules         at most {@link NetworkLimits#MAX_ACCESS_RULES} rules
 */
public record AccessList(AccessAction defaultAction, List<AccessRule> rules) {

	/** No rules; everything is allowed. */
	public static final AccessList ALLOW_ALL = new AccessList(AccessAction.ALLOW, List.of());

	/**
	 * Validates the list and copies the rules.
	 *
	 * @throws NullPointerException     if any component or rule is null
	 * @throws IllegalArgumentException if there are too many rules
	 */
	public AccessList {
		Objects.requireNonNull(defaultAction, "defaultAction");
		rules = List.copyOf(rules);
		if (rules.size() > NetworkLimits.MAX_ACCESS_RULES) {
			throw new IllegalArgumentException("At most " + NetworkLimits.MAX_ACCESS_RULES + " rules: " + rules.size());
		}
	}

	/**
	 * Decides a message.
	 *
	 * @param sourceDevice       the sender
	 * @param sourceAddress      its address
	 * @param destinationDevice  the receiver
	 * @param destinationAddress its address
	 * @param channel            the channel
	 * @return {@code ALLOW} or {@code DENY}
	 */
	public AccessAction decide(DeviceId sourceDevice, Ipv4Address sourceAddress, DeviceId destinationDevice, Ipv4Address destinationAddress,
			NamespacedId channel) {
		boolean allowed = false;
		for (AccessRule rule : rules) {
			if (rule.matches(sourceDevice, sourceAddress, destinationDevice, destinationAddress, channel)) {
				if (rule.action() == AccessAction.DENY) {
					return AccessAction.DENY;
				}
				allowed = true;
			}
		}
		return allowed ? AccessAction.ALLOW : defaultAction;
	}
}
