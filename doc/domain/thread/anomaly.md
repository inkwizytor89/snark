# Anomaly thread

## Current status

The `anomaly` thread can read mission slots, scan, discover an anomaly and
queue a fleet dispatch. **It stops for manual reconciliation after each
dispatch attempt**; automatic continuation to the next anomaly is not
implemented. Browser selectors and
server acceptance have not been verified against the live game. Scanning
can spend lithium and discovery and dispatch can affect the game account.

The thread requires a `source` coordinate expression resolving to exactly one
owned colony and a `ships` ship map with positive counts. Thread-specific
settings override the module's `main` settings. The normal thread `pause` and
`command_limit` settings apply. Each ship type may occur only once; malformed
entries, `all` counts, and non-mobile solar satellites are rejected.

When the worker queue has no queued, delayed, or executing command, the thread
enqueues an `UpdateAnomalyStatusCommand`. Its processor opens the missions tab
for the selected colony and reads the occupied and maximum mission counts. A
failed or invalid read invalidates the in-memory status. If slots are full,
the thread checks again on a later iteration after `pause`. A free-slot
snapshot older than the current `pause` plus one minute is refreshed before
preparation; a timestamp in the future also requires a refresh. The additional
minute allows for scheduling delays between an observation and the next
iteration. When slots are full, each anomaly thread waits until its configured
`pause` has elapsed since the shared snapshot was observed before requesting
another read. Preparation still reads the current slot count again before scanning.

With a free slot, the thread queues `PrepareAnomalyCommand`; the processor
rechecks the status, scans, and identifies the new mission. The shared
coordinator then builds an `AnomalyFleetSendCommand`, a `FleetSendCommand`,
using the configured source and ships. Before the existing fleet processor is
called, the browser checks the selected source, mission identity, coordinates,
send button and empty own-fleet segment. The processor refuses a reduced fleet
when the configured ships are unavailable, and checks the configured ship
input values before advancing to dispatch. A failure before dispatch follows
the normal command retry policy while retaining the discovered workflow. Once
the fleet command finishes, the thread refreshes the mission status and stops
for manual reconciliation. A
successful click or status refresh does not prove that the game accepted the
fleet. A dispatch attempt is reported as an unknown outcome and is not
automatically retried, even when the click and browser cleanup succeed. No
outgoing fleet record or temporary navigator movement is created from this
unconfirmed result. A cleanup failure after an attempted dispatch also leaves
the outcome unknown.

The preparation processor rechecks available slots and stores a workflow record
before scanning, because scanning can spend lithium. It selects the first
available result and identifies the new mission by comparing mission IDs.
After a successful scan response, the browser waits for the old result cards
to be removed and for the displayed discovery actions to match the response's
`returnAjaxList`. Missing or unrecognized results stop the workflow rather than
selecting a stale card. If discovery is attempted after scanning and the command
fails, its unknown-outcome reason identifies both the scan and the most recent
attempted action.
The discovered mission is first stored as `DISCOVERED_PENDING`. Only after the
preparation command completes successfully, including browser-session cleanup,
does the coordinator verify its identity and persist the `READY` phase. A
restart before that confirmation, a failed command, or a mismatch leaves the
workflow blocked for manual reconciliation. Legacy `DISCOVERED` records are
also blocked because they do not prove successful completion.
The record in `cache_entries` under `anomaly_workflow` is also marked before
the fleet command is queued. It records the persistent ID of the thread that
started preparation; only that thread can schedule the fleet and its status
refresh, including after a worker restart once preparation is `READY`. If the owner is stopped or removed,
the workflow waits rather than transferring ownership. Older records without
an owner require manual reconciliation. If preparation fails before any consequential
browser action, its unchanged scan reservation is cleared and the command can
be retried. After an attempted scan, or if the reservation cannot be cleared,
the record remains and blocks a new discovery. A restart during scanning and
any completed dispatch also leave the record in place. The current implementation
does not automatically reconcile or clear that record. Check the actual game
state and reconcile the mission and fleet before any administrative change to
the record; deleting it blindly can cause duplicate actions.

The shared coordinator allows only one anomaly command at a time per worker.
Each command is registered in the scheduling thread's command container and
atomically enqueued only when the worker queue is idle. If the queue rejects
the command, it is not retained as a pending command and can be scheduled on a
later iteration. The status snapshot is in memory and is refreshed after restart.

```properties
anomaly_worker.source=p[1:2:3]
anomaly_worker.ships=explorer:1,transporterLarge:100
anomaly_worker.pause=30S
```
