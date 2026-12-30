# Queue simulator thread

The `queue-simulator` thread consumes queued commands locally without opening
a browser or sending network requests. A `FleetSendCommand` changes the
persisted state: it subtracts ships and cargo from the current source colony,
records a fleet, and increments the fleet and (for expeditions) expedition
slot counts. It does not deliver cargo or return ships until the caller
explicitly completes that command:

```java
List<AbstractCommand> pending = simulator.getPendingCommands();
simulator.completeCommand(pending.getFirst());
simulator.completeAllCommands();
```

`completeCommand` completes one pending command; `completeAllCommands`
completes the currently pending commands in order. Both use the original
command instance. Completion delivers cargo to a known destination colony for
`TRANSPORT` and `STATIONED`; `STATIONED` also adds the ships there. Foreign
destinations are not created. For missions that return, ships return to the
source and cargo returns too except for `TRANSPORT`, whose cargo was delivered
or sent to a foreign destination. Completion releases the fleet slot and, for
expeditions, the expedition slot. The stored fleet's `back` time records
completion; its `visited` time is set at dispatch for expedition history.
Duplicate or unknown completion requests fail. A failed completion is recorded
as a problem and remains pending for retry; completing all stops at the failure,
after retaining earlier successful completions.

Other commands are recorded as successful without simulated state changes and
can also be completed. `getProcessedCommands()` retains all successfully
processed commands; `getPendingCommands()` returns a snapshot of those not yet
completed. These lists and the association between commands and fleets belong
to the simulator instance and are not restored after a restart. Following
actions are enqueued when a command is processed, not
when its simulated fleet is completed.

The no-argument `processNextCommand()` retains this behavior. An overload
accepts a pre-poll check for callers that need to validate the next eligible
command; if the check throws, that command remains queued and unprocessed.
The system-test harness uses it to require explicit acceptance of commands
whose effects are not simulated.

The simulator does not model flight time, fuel consumption, capacity or
combat. Explicit quantities are subtracted as
requested, even if a leave constraint is present. `all` respects the
corresponding leave values. A resource balance that is unknown cannot be
changed; it remains unknown when the command transfers none of that resource.
Fleet records use the processing time as their start and visited time.

Dispatch and completion each commit their database changes transactionally.
Invalid dispatches are marked `CRASHED`, logged, recorded as problems, and their
exceptions are propagated. Negative balances are saved, logged and exposed in
`getProblems()`, but do not prevent processing or completion.

## Configuration

There are no simulator-specific settings. Common settings such as `time` and
`pause` remain available. The former `negative_mode` and `arrival_mode`
entries no longer affect behavior and should be removed.

## Example

```properties
test.simulation.type=queue-simulator
test.simulation.time=on
test.simulation.pause=1S
```

Use a separate test module so the simulator does not replace the real
`consumer` responsible for browser-backed command execution.
