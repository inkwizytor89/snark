# Snark system tests

The system-test harness exercises a single snark worker with real Spring
services, repositories, Flyway migrations, command buffering, and the local
queue simulator. It does not start conductor or a browser, contact a game, or
verify the production WebSocket connection. The simulator applies supported
fleet-send effects and enqueues following actions; other commands do not update
game state. Tests must explicitly supply other external results. See
[Queue simulator](../domain/thread/queue-simulator.md) for its behavior and limits.

## Running

Use JDK 23 and run from the repository root:

```shell
mvn -pl snark -am -Psystem-tests test
```

The `system` JUnit tag and Maven profile select only system tests in `snark`;
the default Maven test run excludes them. The profile uses one fork and disables
parallel JUnit execution. When running directly from an IDE, select the system
tests separately and disable parallel execution.

## Writing a scenario

System tests are under `snark/src/test/java/org/enoch/snark/st`:
`thread` contains a separate `*SystemTest` class for each worker type,
`infrastructure` tests the shared harness, and `support` contains reusable
test infrastructure. Add packages alongside `thread` as other system-test
areas are introduced. Worker tests extend `ThreadSystemTest`.

Name each test after the behavior it verifies and the relevant conditions, not
just the steps it performs. Keep the test body readable as a scenario: extract
coherent setup, actions, and assertions into methods named for their purpose.
Place implementation details inside those methods, while keeping important
inputs and expected outcomes visible at the appropriate level. Avoid wrappers
that add no meaning or hide an assertion's essential behavior.

`CoordinateBuilder` creates persisted fixtures and `worker` initializes a
Spring-wired prototype. For example:

```java
ColonyEntity moon = new CoordinateBuilder("m_1_2_3", colonies)
        .ships("explorer:1,transporterLarge:10")
        .resources("m1000 c500 d300")
        .buildings(Map.of(Building.moonbase, 2L, Building.sensorPhalanx, 1L))
        .build();
```

Ships and resources use the expression formats parsed by `ShipsMap.parse` and
`Resources.parse`; the builder also accepts those types directly. Buildings
are supplied as a map of building types to levels, including for a single
building.
Coordinates use `p`, `m`, or `d` followed by galaxy, system, and position.
`build()` assigns an unused test `cp` and persists the entity; the builder also
accepts a `Planet` instead of a string. Debris coordinates are
available for special fixtures but do not represent owned colonies in the
domain. Use `configure` for other entity fields. `step(worker)` executes one iteration without sleeping
and completes its status update; the production loop performs the same phases
with its normal sleep between them. A blocked step or worker exception fails
the test. Inspect `queued()` before calling `consume(count)`; consumption uses
the real `QueueSimulatorThread` and fails if an eligible command is unavailable
or the simulator has reported a problem.
`consume(count)` also rejects commands whose effects are not simulated. To
consume one deliberately without applying its effects, pass the exact command
instance: `consume(1, command)`. The check applies to the command actually
selected by the queue, not merely to the first item returned by `queued()`;
delayed and slot-blocked commands retain their normal eligibility rules.
Explicit acceptance does not simulate browser results or update game state.
Dispatched fleets remain in transit until `simulator.completeCommand(command)`
or `simulator.completeAllCommands()` is called; use
`simulator.getPendingCommands()` to inspect pending commands.
Assert the exact command types, values, and absence of unexpected commands.

Use queue patterns to describe expected commands:

```java
assertQueue(queued()).containsExactly(
        fleetSend().from(moon).to("p_1_102_16")
                .mission(Mission.EXPEDITION).ships("explorer:1,transporterLarge:10")
);
```

`containsExactly` checks queue size and order; `containsExactlyInAnyOrder`
checks size without requiring an order. Each pattern checks its command type
and only the explicitly specified fields. `ships` checks the complete fleet
composition. Use `openPage`, `loadColonies`, and `updateFleetEvents` patterns
for those command types, and `build().colony(colony).technology(technology, level)`
for a building command. Common `runType` and `hash` checks are also available.

For multi-step scenarios, reuse the same worker, consume its commands, commit
the changed state through repositories, and step again. Some workers retain
buffered command state and may require another iteration before producing
fresh work. A test may use `JdbcTemplate` or SQL fixtures for larger setups.
The browser-boundary test demonstrates passing a controlled `GIUrl`
result to a real processor; it is separate from simulator consumption.
`AnomalyThreadSystemTest` instead polls the real queue and runs the dispatcher
with controlled browser interfaces, exercising durable H2 workflow transitions
and coordinator reconstruction. Its simulated actions do not prove that the
game accepted a discovery or fleet dispatch.

## Isolation and limitations

The test application uses a uniquely named in-memory H2 datasource in PostgreSQL
mode and applies the production Flyway migrations. Its Hibernate naming
strategy omits the hard-coded production catalog from entity mappings, so the
unique test database can be used without changing production mappings. Before
every test the harness verifies the datasource URL, truncates application
tables with referential integrity temporarily disabled, preserves Flyway history, resets the runtime
state used by the current scenarios, and registers a new simulator queue.
Cleanup destroys created workers. `ThreadManager`, `WorkerLifecycle`, and the
WebSocket client are test substitutes; scheduled jobs are not enabled, startup
properties are empty, and constructing Playwright during a test fails. The controlled
browser result is supplied explicitly rather than contacting a website.
The test thread also blocks `Cleaner` access. Cleanup attempts to destroy
every tracked worker, close every registered guard, and reset runtime state,
even when another cleanup action fails; all cleanup failures are reported.
Alarm and notification sound entry points are guarded on the test thread;
`recordAlarmEvents()` explicitly substitutes the defense alarm and returns its
recorded start and stop requests without playing sound.

The current static reset uses test-only reflection for `Navigator`,
`MessageService`, `TechnologyService`, `BuildingCost`, and `Core`, because
those objects do not expose reset APIs. The reset covers the state used by
current scenarios, not every singleton in the application.
Add reset handling and isolation tests when a new scenario uses other mutable
singletons or background resources. The constructor guard applies to the test
thread and is not a general network firewall. All construction and static guards
are limited to that thread and are installed after the Spring context starts.
Tests must not start unmanaged threads or use other network/browser APIs;
explicitly substitute new external boundaries when adding scenarios.
`ConsumerThread` catches errors from its browser setup, so its scenarios need a
controlled browser/session boundary and explicit error assertions rather than
relying on a guard to fail the test. GUI, arbitrary network and DNS access,
other browser construction paths, and activity during context startup are not
globally blocked. H2 tests do not establish PostgreSQL compatibility.
