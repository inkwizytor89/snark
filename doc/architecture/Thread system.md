# Thread system

Threads are the runtime units that execute the configured behavior. They run in a loop, checking conditions and pushing commands to the queue.

## Thread architecture

All threads extend [`AbstractThread`](../../snark/src/main/java/org/enoch/snark/instance/si/module/AbstractThread.java) and run in a loop that:

1. Checks time-based scheduling and conditions.
2. Calls `onStep()` to generate work-specific commands.
3. Pushes command batches to the core queue with a rate limit.
4. Sleeps for the configured pause duration.

If an iteration throws an exception, the thread records the failure and waits
for the configured pause before trying another iteration.

Thread types include:

- `ConsumerThread` — pulls commands from the queue and dispatches to processors
- `BuildThread` — generates building and upgrade commands
- `FleetThread` — generates fleet dispatch commands
- `DefenseThread` — generates defense commands
- `ScanThread` — generates scan and analysis commands
- `SpaceThread` — tracks space operations and movement
- `HuntingThread` — hunting and targeting logic
- `UpdateThread` — updates research, colonies, and fleet data
- `DefineThread` — defines and scopes targets
- `ExpeditionThread` — expedition command generation
- `EventThread` — handles event processing
- `AnomalyThread` — reads anomaly status, discovers and dispatches one mission, then requires manual reconciliation

## Thread configuration

The database-backed `DatabaseThreadManager` reconciles active thread entities, creates their worker beans, and starts or stops their executors. Each thread loads its definition defaults, then overlays configuration from the module's `main` thread and finally its own `ThreadEntity.configs`; thread-specific values take precedence.

The consumer's browser session, lobby pause, and process-level recovery are described in [Instance lifecycle and recovery](Instance%20lifecycle%20and%20recovery.md).
The deterministic worker test harness is described in [Snark system tests](Snark%20system%20tests.md).

## Configuration system

Configuration is provided through property files. The naming scheme is:

```
module_name.thread_name.key=value
```

Database-backed thread definitions are also reconciled by `DatabaseThreadManager`
every 30 seconds. It evaluates the `time` and `conditions` fields on each
`ModuleEntity` and `ThreadEntity`: an inactive module stops all its threads, and
a thread runs only when both the module and thread are active. Eligible
definitions run as prototype Spring instances; updated definitions are
restarted, and ineligible or deleted definitions are stopped. The manager does
not load thread or module configuration rows or build their `ThreadMap`.
This lifecycle remains separate from the existing `Core` property-file lifecycle.
Each database-managed `AbstractThread` receives its corresponding `ThreadEntity`.
The entity supplies its common runtime settings, while scheduling and condition
evaluation remain exclusively in the manager.

The common `time`, `pause`, `command_limit`, and `conditions` settings
are columns on the database `threads` table, rather than rows in `config`.
Module-level `time` and `conditions` are columns on `modules`. Thread `name`
and `type` are also stored on `threads`.

Example from `swarn.properties`:

```
attack.time=on
attack.start_conditions=[{"type": "RESOURCE_COUNT","planet": "target","resourcesCount": "4kk"}]
attack.source=#cache_key('swarm_nest')
attack.target=#farm(#source)
attack.mission=ATTACK
attack.ships_wave=espionageProbe:-2
attack.speed=50
attack.command_limit=2
attack.pause=4S
```

### Configuration resolution

Each thread definition starts with its declared defaults. Runtime config values are then
overlaid first from the module's `main` thread and finally from the thread's own config
entities. Thread-specific values therefore take precedence over module defaults.

## Global control configs

These configs control all threads uniformly:

| Config | Meaning | Example |
|---|---|---|
| `time` | Schedule when thread runs (on/off or time ranges) | `on`, `09:00-18:00` |
| `pause` | Sleep duration between loop iterations | `4S`, `10M` |
| `type` | Thread type (for instantiation) | `consumer`, `build`, `fleet` |
| `command_limit` | Max commands to queue per loop | `2`, `4` |

## Thread-specific configs

Different thread types use domain-specific keys:

| Config | Used by | Meaning |
|---|---|---|
| `source` | Most work threads | Source coordinate(s) for commands |
| `target` | Send/dispatch threads | Destination coordinate(s) |
| `mission` | Fleet threads | Fleet mission type (ATTACK, TRANSPORT, etc.) |
| `ships` / `ships_wave` | Fleet threads | Ship composition or wave sequence |
| `start_conditions` | Most work threads | Conditions that must be true to run |
| `strategy` | Hunting/scan threads | Behavior strategy |
| `command_limit` | All threads | Max commands queued per iteration |
| `expired_time` | Work threads | TTL for generated commands |

## Coordinate and command expressions

Source and target use coordinate expressions:

- Literals: `p[2:4:7]`, `m[1:2:3]`
- Functions: `#farm(#source)`, `#next(#source)`, `#prev(#source)`
- Cache references: `#cache_key('swarm_nest')`
- Database queries: `Colony|SELECT ...`
- Symbolic: `#source`, `#target`, `#fly_points`

These are resolved by [`GlobalExpressionService`](../../snark/src/main/java/org/enoch/snark/expression/global/GlobalExpressionService.java) at runtime.

## Configuration example

From `swarn.properties`:

```
attack.time=on
attack.start_conditions=[{"type": "RESOURCE_COUNT","planet": "target","resourcesCount": "4kk"}]
attack.source=#cache_key('swarm_nest')
attack.target=#farm(#source)
attack.mission=ATTACK
attack.ships_wave=espionageProbe:-2
attack.speed=50
attack.command_limit=2
attack.pause=4S
```

Broken down:

- `attack.time=on` — Attack thread always runs (within module schedule)
- `attack.source` — Source coordinate from cache
- `attack.target` — Target farm derived from source
- `attack.start_conditions` — Conditions that must pass before generating attack commands
- `attack.command_limit` — Queue at most 2 attack commands per loop
- `attack.pause` — Wait 4 seconds between iterations

## Important types

- [`AbstractThread`](../../snark/src/main/java/org/enoch/snark/instance/si/module/AbstractThread.java) — base class for all threads; handles loop, config loading, and queue management
- [`ThreadMap`](../../snark/src/main/java/org/enoch/snark/instance/si/module/ThreadMap.java) — legacy configuration accessors and shared key constants
