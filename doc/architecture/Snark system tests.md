# Snark system tests

The system-test harness exercises a single snark worker with real Spring
services, repositories, Flyway migrations, command buffering, and the local
queue simulator. It does not start conductor or a browser, contact a game, or
verify the production WebSocket connection. The simulator marks commands as
successful and enqueues following actions; it does not execute the game action
or update the database. Tests must explicitly supply external results.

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

System tests are in
`snark/src/test/java/org/enoch/snark/instance/si/module`. Add a separate
`*SystemTest` class extending `ThreadSystemTest` for each worker type.
`colony` and `worker` prepare persisted fixtures and initialize a
Spring-wired prototype. `step(worker)` executes one iteration without sleeping
and completes its status update; the production loop performs the same phases
with its normal sleep between them. A blocked step or worker exception fails
the test. Inspect `queued()` before calling `consume(count)`; consumption uses
the real `QueueSimulatorThread` and fails if an eligible command is unavailable.
Assert the exact command types, values, and absence of unexpected commands.

For multi-step scenarios, reuse the same worker, consume its commands, commit
the changed state through repositories, and step again. Some workers retain
buffered command state and may require another iteration before producing
fresh work. A test may use `JdbcTemplate` or SQL fixtures for larger setups.
The browser-boundary test demonstrates passing a controlled `Wd`/`GIUrl`
result to a real processor; it is separate from simulator consumption.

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
properties are empty, and constructing `Wd` during a test fails. The controlled
browser result is supplied explicitly rather than contacting a website.

The current static reset uses test-only reflection for `Navigator`,
`MessageService`, and `Core`, because those objects do not expose reset APIs.
Add reset handling and isolation tests when a new scenario uses other mutable
singletons or background resources. The constructor guard applies to the test
thread and is not a general network firewall. Tests must not start unmanaged
threads or use other network/browser APIs; explicitly substitute new external
boundaries when adding scenarios. H2 tests do not establish PostgreSQL
compatibility.
