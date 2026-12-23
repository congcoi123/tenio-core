# Historical local application workload — December 23, 2026

These results describe a real game server and SDK/browser load clients on a
single Windows PC with two worker JVMs and a disposable local PostgreSQL
fixture. The results were recorded using the earlier monolithic 1.3.0
framework during development, before the modular 2.0.0 candidate. They are
not a benchmark of released 2.0.0. No application source, game map, player
identifiers, credentials or private deployment information are included.

| Measurement | WebSocket, 64 guests | Staged TCP, 32 guests |
| --- | ---: | ---: |
| Ready clients | 64/64 | 32/32 |
| Measured interval | 38.01 s | 38.001 s |
| Inputs sent | 48,640 | 24,320 |
| Cumulative acknowledged inputs | 48,640 | 24,320 |
| Outstanding measured inputs | 0 | 0 |
| Observed acknowledgement p99 | 66 ms | 56 ms |
| Maximum measured pending inputs per guest | 2 | 2 |

The WebSocket run used admission waves of 16 to respect the existing
per-address connection limit. Thirty-two clients crossed to the other worker.
The TCP run admitted guests in a simultaneous burst and used the official SDK.
These are acknowledgement observations including the application tick and
client timing, not bare network RTT measurements.

## Authoritative world profile in the TCP interval

A Java Flight Recorder measurement of the same 32-guest TCP workload recorded:

| Measurement | Value |
| --- | ---: |
| Simulation steps | 760 |
| Stepped-cycle p99 | 0.299 ms |
| Stepped-cycle maximum | 5.694 ms |
| Driver interval p99 | 11.666 ms |
| Discarded catch-up time | 0 ms |
| Sampled peak command queue | 32 |
| Sampled peak completion queue | 3 |
| Recording data-loss events | 0 |
| Applied measured inputs | 24,320 |
| Rejected measured inputs | 0 |

All guests completed the measured finite stationary workload. This does not
establish sustained-load capacity, combat throughput, multi-host failover,
production safety, or acceptance of the later reactor artifacts. Repeat the
application-specific workload on the exact candidate before release.
