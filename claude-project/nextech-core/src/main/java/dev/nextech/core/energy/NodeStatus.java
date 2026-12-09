package dev.nextech.core.energy;

/**
 * Last-tick view of one node, for tools and displays.
 *
 * @param nodeId      the node
 * @param kind        its kind
 * @param active      {@code false} for an open switch or tripped breaker
 * @param networkId   network id, or {@code -1} if the node is not in a network
 * @param produced    energy its producer delivered last tick
 * @param received    energy its consumer received last tick
 * @param requested   energy its consumer requested last tick
 * @param storageNet  net storage exchange last tick (positive = charged, negative = discharged)
 * @param load        energy that passed through this breaker last tick, {@code -1} if not measured
 *                    (not a breaker, or the fast path ran and the load was certainly below every limit)
 */
public record NodeStatus(long nodeId, NodeKind kind, boolean active, int networkId,
						 long produced, long received, long requested, long storageNet, long load) {
}
