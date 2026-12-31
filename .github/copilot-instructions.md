# Project instructions

## Project overview

This repository contains a multi-instance Java system composed of three main parts:

- `common`: shared implementations and common contracts used by both `conductor` and `snark`.
- `conductor`: the orchestration layer that manages multiple independent `snark` instances.
- `snark`: the worker/agent instance that executes the configuration assigned to it.

## Architecture

The `doc` folder contains the project documentation and should be treated as the primary source of design and domain explanations. It describes the architecture, domain rules, and implementation decisions in a structured way so that new contributors can find the relevant information without guessing. The `## Documentation` section is a short index explaining what is documented in more detail in the files inside `doc`.

`common` contains reusable code shared between the modules so the conductor and worker stay aligned on communication contracts and utility behavior.

`conductor` starts, stops, and monitors many independent `snark` instances. Each instance is identified by an `instanceId` and is assigned its own database configuration. Communication between the conductor and worker instances is performed through WebSockets. The conductor owns lifecycle operations, requests status when needed, and accepts bounded status updates from connected instances.

`snark` is a single instance of the worker. It follows the task/configuration assigned by the conductor. If a database is provided to the instance, it uses that database. Otherwise, it creates and uses its own local H2 database. It reacts to conductor commands and status requests and publishes a compact status summary while connected.

## Operating model

- `conductor` owns orchestration, instance lifecycle, and status reporting.
- `snark` executes runtime logic for a single configured instance.
- Each `snark` instance is isolated by its `instanceId` and its assigned database context.
- The conductor may start, stop, and query the state of any `snark` instance at any time.

## Documentation and comments

All project documentation, code comments, and inline explanations must be written in English.

Keep comments clear, brief, and factual. Do not mix English and Polish in project docs or source comments.

## Documentation

### Domain

- Domain-specific documentation and behaviour definitions for this project are in the `doc/domain` folder; it describes the business rules and domain concepts used by the application.
- Player domain: see [doc/domain/Player.md](../doc/domain/Player.md) for the player model, main player, research ownership, and planet/moon relationships.
- Coordinate domain: see [doc/domain/Coordinate.md](../doc/domain/Coordinate.md) for coordinate types, parsing, and the relationship between planets, moons, targets, and debris.
- Ships domain: see [doc/domain/Ships.md](../doc/domain/Ships.md) for fleet composition, ship maps, fleet persistence, and fleet dispatch processing.
- Expression functions: see [doc/domain/Expression.md](../doc/domain/Expression.md) for the complete list of supported SpEL functions, their parameters, and return types.
- Configuration model: see [doc/domain/Configs.md](../doc/domain/Configs.md) for modules, threads, config entries, file import/export, types, the GUI Configs tab, and runtime activation.
- Configuration service: see [doc/domain/ConfigService.md](../doc/domain/ConfigService.md) for module, thread, and configuration management operations.
- Threads: see the thread-specific guides in [doc/domain/thread](../doc/domain/thread); each guide describes a thread's purpose, configuration, and usage examples.
  - Build: builds structures on selected colonies and can arrange resource transport; see [doc/domain/thread/build.md](../doc/domain/thread/build.md).
  - Consumer: maintains the browser game session and processes queued commands; see [doc/domain/thread/consumer.md](../doc/domain/thread/consumer.md).
  - Defense: monitors hostile fleets and can trigger alarms or fleet-retreat actions; see [doc/domain/thread/defense.md](../doc/domain/thread/defense.md).
  - Define: evaluates configured expressions and stores their results in the cache; see [doc/domain/thread/define.md](../doc/domain/thread/define.md).
  - Event: is intended to track event-count changes and notify when the count increases; see [doc/domain/thread/event.md](../doc/domain/thread/event.md).
  - Expedition: plans expeditions from selected colonies using a configured ship composition; see [doc/domain/thread/expedition.md](../doc/domain/thread/expedition.md).
  - Fleet: creates fleet dispatch plans from configured sources, targets, missions, and conditions; see [doc/domain/thread/fleet.md](../doc/domain/thread/fleet.md).
  - Hunting: is intended to monitor active players and prioritize potential hunt targets; see [doc/domain/thread/hunting.md](../doc/domain/thread/hunting.md).
  - Queue simulator: processes queued commands locally for simulation without browser or network access; see [doc/domain/thread/queue-simulator.md](../doc/domain/thread/queue-simulator.md).
  - Scan: is intended to select unscanned targets in a configured area for discovery; see [doc/domain/thread/scan.md](../doc/domain/thread/scan.md).
  - Space: analyzes configured galaxy/system ranges and schedules galaxy-data refreshes; see [doc/domain/thread/space.md](../doc/domain/thread/space.md).
  - Update: refreshes navigator, colony, fleet, and message state used by other threads; see [doc/domain/thread/update.md](../doc/domain/thread/update.md).

### Architecture

- Architecture and system-level design notes are in the `doc/architecture` folder; it documents the project structure, component boundaries, and technical design.
- Action execution flow in conductor: see [doc/decisions/Action in conductor.md](../doc/decisions/Action%20in%20conductor.md). This document explains that the conductor owns the action list and that GUI/terminal actions must pass through the conductor instead of invoking worker logic directly.
- Action processing in snark: see [doc/architecture/Action processing in snark.md](../doc/architecture/Action%20processing%20in%20snark.md) for the command transfer object, dispatcher, and consumer-thread flow.
- Conductor-worker WebSocket contract: see [doc/architecture/WebSocket protocol.md](../doc/architecture/WebSocket%20protocol.md) for message envelopes, registration, status responses, and compatibility rules.
- Status communication implementation and follow-up: see [doc/architecture/Status communication evolution plan.md](../doc/architecture/Status%20communication%20evolution%20plan.md) for bounded status summaries, pushed updates, colony pagination, and remaining migration work.
- WWW widgets: see [doc/architecture/WWW widgets.md](../doc/architecture/WWW%20widgets.md) for the conductor's web widgets and their test page.
- Thread system: see [doc/architecture/Thread system.md](../doc/architecture/Thread%20system.md) for threads, modules, configuration resolution, and the config property format.

### Decisions

- Decision records and implementation constraints are stored in `doc/decisions`; each note describes a design choice, the rationale behind it, and the relevant enforcement rules.
- Distributed documentation: see [doc/decisions/Distributed documentation.md](../doc/decisions/Distributed%20documentation.md) for the rule that overviews stay brief and point to one detailed source instead of repeating the same content.

## Repository guidance

- Prefer concise, readable, maintainable code.
- Keep architectural decisions explicit in code and documentation.
- Do not add unnecessary modules or duplicated logic.
- When the project evolves, maintain the separation of responsibilities between `common`, `conductor`, and `snark`.
- The Git-ignored `workspace` directory may contain local environment settings. Check `workspace/environment.properties` for the configured Java installation before running builds; do not commit machine-specific workspace settings.

## File size rule

This file must remain below 300 lines. If it grows beyond that limit, it should be reduced and restructured to stay within the limit.
