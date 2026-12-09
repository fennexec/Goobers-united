# NexTech — Network System (simulated computer networks)

> **Archived 2026-12-09. NOT the current design.** Pre-M4 sketch, superseded first by the advanced M4 proposal (docs/archive/NETWORK_SYSTEM-advanced-proposal-M4.md) and then by the simplified M4 design (docs/NETWORK_SYSTEM.md). Kept unmodified below this note.

Status: **Design only.** Implementation is planned for M4 (engine) and M5 (in-world).

> **Two different "networks".** The *simulated* network described here (Ethernet, IP,
> DHCP inside the game world) runs entirely in server memory, in `dev.nextech.core.netsim`.
> Minecraft's *real* client/server packets live in `dev.nextech.mod.sync` and are only used
> to show simulation results to players. A simulated packet never becomes a Minecraft packet.

## 1. Layers

| Layer | Concepts | Notes |
|---|---|---|
| L1 physical | `PhysicalLink` (Ethernet cable chain, wireless association), `LinkSpec` | bandwidth (bytes/tick), latency (ticks), loss probability (seeded) |
| L2 data link | `MacAddress`, `BroadcastDomain`, switches, access points | forwarding tables computed from topology |
| L3 network | `Ipv4Address`, `Subnet` (CIDR), routers, `RoutingTable` | connected and static routes first |
| Services | DHCP, name service, diagnostics | bound to ports via `NetworkService` |
| Application | sockets used by computer apps (docs/COMPUTER_SYSTEM.md) | |

## 2. Identity and addressing
- **MAC address:** 48 bit, assigned once per network interface (NIC capability instance) and
  persisted. Format: locally administered unicast, with prefix `02:4E:58` ("NX") followed by
  24 bits from a global, persisted allocator. Collisions are impossible by construction, and
  checked on load.
- **IPv4:** real 32-bit addressing and CIDR subnets. Private ranges (10/8, 172.16/12,
  192.168/16) are recommended in the UI, but any address is allowed (it's a closed world).
- **Static configuration:** address, prefix, gateway, DNS server. It is validated server-side:
  the address must be inside the subnet and not the network or broadcast address. A duplicate
  address is detected by a gratuitous-ARP-equivalent check and reported.
- **DHCP:** pool, exclusions, reservations (MAC → IP), lease time in game ticks
  (default 24 000 = one Minecraft day). Leases persist and expire deterministically in the tick loop.
- **Name service:** hostnames `<host>.<domain>`. Hosts register automatically when they get a
  DHCP lease. Static records can be added. Resolution follows the client's configured DNS server.

## 3. Topology and recalculation
- Wired links come from cable chains, compressed like power cables. Wireless links come from
  AP range checks using a per-dimension spatial hash keyed by chunk section.
- **Broadcast domain:** a connected component of L2 devices that stops at router ports.
- **Dirty tracking:** a link change marks its broadcast domain. Forwarding tables (BFS
  shortest paths, ties broken by canonical port order) and routing tables affected by it are
  rebuilt during the next tick's topology phase. Nothing is rebuilt globally.
- Wireless associations are recomputed only when an endpoint or AP is added, removed or moved.

## 4. Packets
```
SimPacket { srcMac, dstMac, srcIp, dstIp, ttl, protocol, srcPort, dstPort, payload, sizeBytes }
```
- Payloads are small typed records with a codec, so captures can be inspected and payload size is bounded.
- Each link direction has a **token bucket** (bandwidth) and a **delay line** (latency). Each
  device has a bounded FIFO queue. Packets arriving at a full queue are dropped and counted.
- **Per-tick budget:** at most N packet hops or M ms per tick (config). Leftover work carries
  over in FIFO order, which keeps it deterministic.
- **Per-device send rate limit** stops one in-game program from flooding the server.
- TTL decrements at each router. An ICMP-like "time exceeded" reply makes traceroute possible.

## 5. Security
Routers and firewalls evaluate access rules from the Security Engine (principal, subnet, port,
protocol). Isolated networks are simply broadcast domains with no route between them.
Network configuration changes need the `nextech:network.configure` permission on the device.

## 6. Diagnostics
`ping`, `traceroute`, interface counters (tx/rx packets and bytes, drops), DHCP lease table,
route table dump, and a bounded per-interface capture ring buffer (admin only). These are
available as `/nextech net …` commands and, later, as computer apps.

## 7. Persistence
`NetworkState` SavedData (per dimension): links metadata, interface configs, DHCP leases, name
records. The MAC allocator is global. Schema-versioned and migrated like all NexTech data
(docs/DATA_SYSTEM.md).

## 8. Determinism
Canonical device ordering, seeded randomness for loss (seed derived from world seed and link
id), FIFO queues, and fixed processing order in the network phase of the tick pipeline
(ARCHITECTURE.md §11.2).
