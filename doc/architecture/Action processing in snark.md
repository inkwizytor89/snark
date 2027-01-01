# Action processing in snark

`AbstractCommand` is the transfer object for work executed by `snark`. It carries status, hashes, tags, queue metadata, and optional follow-up actions.

## Processing flow

1. `ConsumerThread` pulls a command from `CommandDeque`.
2. The command is passed to `CommandProcessor`.
3. `CommandProcessor` marks the command as `IN_PROGRESS`.
4. The matching processor executes the command-specific workflow.
5. The processor returns an `ExecutionIssue`, and the consumer thread updates status, retries, or schedules follow-up work.

This keeps command creation, dispatch, and execution separated.

## Browser action outcomes

The consumer tracks potentially non-idempotent browser actions for each command.
If a processor fails or returns an issue after an action was attempted, the
command is marked `CRASHED` with `ACTION_OUTCOME_UNKNOWN` and is not placed
back on the consumer's retry queue. A failure before an action remains eligible
for the existing retry policy. This is conservative: a failed click or a partial
batch may not have changed the game, but the consumer cannot safely assume that.
For commands that attempt multiple differently named actions, the failure reason
reports both the first and the most recent attempt.
Follow-up actions are scheduled only after a successful processor return.

This tracking is in memory and applies only to the current command. It does not
deduplicate newly generated commands, survive a process restart, or prove that
the game accepted an apparently successful click. Database rollback cannot undo
a browser action; a failure after dispatch requires reconciliation with game
state. Fleet dispatches rejected by the reader are not saved as outgoing fleets
or added to the navigator.

The colony refresh processor reads through a `ColonyReader` before comparing
and persisting the result. A read failure leaves stored colonies untouched;
database failures propagate so the transaction can roll back. The active
consumer uses the Playwright reader. Colony refresh
publishes follow-up commands, invalidates the expression cache and initializes
the last-visited colony after the database transaction commits. These
in-memory effects are not durable and cannot be recovered automatically if
the process stops after commit.

Resource, fleet, defense, facility, lifeform, research and technology queue
state is read by `GameStateReader` through browser-node adapters. `GIUrl`
uses a `GamePage` adapter for navigation and the accompanying state updates.
The experimental Playwright session provides command paths for colony refresh,
opening a component, refreshing research, reading fleet events, building,
sending and reading messages, dispatching and recalling fleets, and analyzing
and spying from a galaxy view. Actions require an action-capable session
and an active command scope. They record an attempt before the final click.
`CommandExecution` applies the retry policy to the browser session,
retaining the attempt until the transactional dispatcher returns, including
commit failures. The Playwright path has been exercised in an isolated real
browser with synthetic pages, not against the actual game.
Fleet dispatch follows the existing processor's persistence and rejection
logic; absence of a decision dialog does not prove that the game accepted the
fleet. Anomaly fleet attempts are not recorded as successful outgoing fleets
without confirmed acceptance; see [Anomaly thread](../domain/thread/anomaly.md).
Successful clicks do not prove the game accepted an action. Other commands are
explicitly rejected. A failed fleet event read does not replace the
navigator's event list and is reported as an issue. Resource
values are parsed together
before changing a colony, preventing a partial update when a value is
invalid. Missing or invalid technology levels fail the read.

Fleet recall matches outbound events by mission, source and destination,
including colony type. It can match multiple
fleets with the same mission and coordinates. A failed event refresh after a
recall is reported as an unknown action outcome rather than success. The
Playwright recall flow has been exercised only with a synthetic browser page.

The experimental galaxy analysis checks the selected system inputs and parses
all 15 positions before changing targets. It adds observed planets and moons
but does not delete stale targets: row presence alone does not establish that
the game has fully populated the view. It rejects changed ownership of an
existing target rather than attaching an unsaved player. Commands requesting
espionage preflight each pending target against the same command's snapshot,
the selected system and the current row; the attempt is marked before each
click. A previously present hostile marker prevents a click, and a missing
marker after the click causes an unknown outcome. The marker does not prove
that a report will arrive. The command's in-memory position map and
`MessageService` are not rolled back with the database transaction. Safe
synchronization and reconciliation of removed targets remain open. Selectors,
marker behavior and snapshot readiness have not been verified against the game.

Message processing uses a session-owned reader. It saves the actual report page
rather than whichever page happened to be open before navigation, skips
individual duplicate IDs, and schedules missing-target scans for the report's
actual galaxy and system. The experimental Playwright reader rejects links
outside the game origin and checks the loaded message ID. It currently requires
at least one report link and all report sections; empty inboxes and reports
without sufficient detail fail instead of being treated as complete. Page
readiness, pagination, report format and browser selectors remain unverified.
The existing message factory classifies every fetched message as espionage, and
message-service updates and missing-target scans are deferred until commit,
but remain in-memory effects and are not durable across process failure.

## Command to processor mapping

| Command | Processor | Notes |
|---|---|---|
| `BuildCommand` | `BuildProcessor` | Building and upgrading work |
| `FleetSendCommand` | `FleetSendProcessor` | Fleet dispatch flow |
| `GalaxyAnalyzeCommand` | `GalaxyAnalyzeProcessor` | Galaxy scan flow |
| `LoadColoniesCommand` | `LoadColoniesProcessor` | Colony refresh flow |
| `OpenPageCommand` | `OpenPageProcessor` | UI navigation flow |
| `ReadMessageCommand` | `ReadMessageProcessor` | Inbox reading flow |
| `RecallCommand` | `RecallProcessor` | Fleet recall flow |
| `SendMessageToPlayerCommand` | `SendMessageToPlayerProcessor` | Message sending flow |
| `UpdateFleetEventsCommand` | `UpdateFleetEventsProcessor` | Fleet event refresh flow |
| `UpdateAnomalyStatusCommand` | `UpdateAnomalyStatusProcessor` | Reads anomaly mission slot counts |
| `PrepareAnomalyCommand` | `PrepareAnomalyProcessor` | Scans and discovers one mission |
| `AnomalyFleetSendCommand` | `FleetSendProcessor` | Preflights the anomaly mission before the existing fleet flow |
| `UpdateResearchCommand` | `UpdateResearchProcessor` | Research refresh flow |

`UpdateHighScoreCommand` is also an `AbstractCommand`, but it is not routed
through `CommandProcessor` in the current consumer flow. An experimental
Playwright reader can be called explicitly; it requires a confirmed selected
area and nonempty ranking rows. Its selectors and asynchronous updates have not
been verified in a real browser, and it does not persist ranking data.

## Important types

- [`AbstractCommand`](../../snark/src/main/java/org/enoch/snark/action/command/AbstractCommand.java) defines the shared command state.
- [`CommandProcessor`](../../snark/src/main/java/org/enoch/snark/action/processor/CommandProcessor.java) dispatches the command to a concrete processor.
- [`ConsumerThread`](../../snark/src/main/java/org/enoch/snark/instance/si/module/consumer/ConsumerThread.java) consumes queued commands and applies retry handling.
