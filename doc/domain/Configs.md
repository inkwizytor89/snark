# Configuration model

## Scope and terminology

Configuration is organized as **modules**, **threads**, and **config entries**:

- A **module** groups related threads and has module-level scheduling settings.
- A **thread** is a configured worker of a particular type, belonging to one module.
- A **config entry** is a key/value pair scoped to a module and thread.

The worker stores module and thread configuration in its database. Common thread
settings (`time`, `pause`, `command_limit`, and `conditions`) are columns on the
thread entity; module `time` and `conditions` are columns on the module entity.
Other values are stored as config entries associated with a thread.

The main implementation and data contracts are
[`ConfigService`](../../snark/src/main/java/org/enoch/snark/config/ConfigService.java),
[`ConfigFiles`](../../common/src/main/java/org/enoch/common/config/ConfigFiles.java),
[`ModuleEntity`](../../snark/src/main/java/org/enoch/snark/db/entity/ModuleEntity.java),
[`ThreadEntity`](../../snark/src/main/java/org/enoch/snark/db/entity/ThreadEntity.java),
[`ConfigEntry`](../../common/src/main/java/org/enoch/common/config/ConfigEntry.java),
and [`ConfigDefinition`](../../common/src/main/java/org/enoch/common/config/ConfigDefinition.java).
For the service operations, see [ConfigService domain](ConfigService.md).

## Configuration files and entries

Property files use the form:

```properties
module_name.thread_name.key=value
```

For example:

```properties
combat.main.source=p[2:4:7]
combat.fleet.target=p[2:5:8]
combat.fleet.time=on
```

At startup, `ConfigService` reads the configured properties file, converts each
property into a [`ConfigEntry`](../../common/src/main/java/org/enoch/common/config/ConfigEntry.java),
and applies the entries to the database. `ConfigEntry.parse(...)` separates the
module, thread, key, and value from a property. A file can also use the
`global.template` property to include another properties file. Entries from an
included file are prepended to the entries already collected; when that file
includes another template, the nested file's entries are prepended first.
Consequently, nested template entries precede their containing template's
entries, and included entries precede entries from the file that references
them.

The `main` thread name has a special configuration role: it is the container
for entries intended as defaults for its module, rather than a worker thread to
execute. Where module-default resolution is used, a value explicitly set on a
specific thread takes precedence over the corresponding `main` value. Module
configuration edits use `ConfigEntry` with `thread=main`; module `time` and
`conditions` update the module's scheduling fields, while other keys are stored
as entries on the `main` thread.

## Types and definitions

Config values are persisted as strings, while their definitions carry a Java
type as metadata. [`ConfigDefinition`](../../common/src/main/java/org/enoch/common/config/ConfigDefinition.java)
describes the key, current value, type, temporary flag, and help text;
[`ThreadDefinition`](../../common/src/main/java/org/enoch/common/config/ThreadDefinition.java)
groups those definitions with a thread's name, type, and description.

Common types include `String`, `Schedule` for `time`, `Duration` for `pause`,
and domain types such as `Coordinate`, `ShipMap`, or `ShipsMap`. The declared
type helps the GUI choose an appropriate editor; the stored value remains a
string representation. Thread types and their available default config
definitions are registered by
[`ThreadType`](../../snark/src/main/java/org/enoch/snark/config/ThreadType.java)
and the thread-specific `*Definition` classes.

## GUI: Configs tab

In the conductor GUI, select an instance and open its **Configs** detail tab.
The tab groups configuration by module and thread. It can:

- refresh the instance's configuration and export it to a properties file;
- add a thread by choosing its type, module, and name;
- add, edit, save, or delete config entries on a module's `main` container or
  on an individual thread;
- edit module settings independently using each setting's type-specific editor,
  Save, and Delete actions;
- move a thread to another module, or delete a thread or an entire module.

The **Overview** tab can import a properties file into the selected worker.
Without choosing an upload, Import reads the file configured by that instance's
`properties` field in `config.json`. A chosen local file overrides that default;
its entries and templates are parsed by the conductor and sent through the
normal config-set request.

Deleting the built-in module `time` or `conditions` setting restores its
default; deleting another module `main` entry removes that config entry.

The GUI uses the type and description metadata returned by the worker to label
settings and open type-specific editors when available. Export writes the
worker's current database configuration to the requested path on the worker;
the default path is `export.properties`.

The GUI is implemented in
[`app.js`](../../conductor/src/main/resources/static/js/app.js). Configuration
definitions and updates are exchanged between conductor and worker through
[`InstanceConfigService`](../../conductor/src/main/java/org/enoch/conductor/config/InstanceConfigService.java)
and [`SnarkWebSocketClient`](../../snark/src/main/java/org/enoch/snark/ws/SnarkWebSocketClient.java).

## Runtime activation and lifecycle

A module is eligible to run when its schedule (`time`) is on and its
`conditions` evaluate to true. A thread runs only when its module is eligible
and the thread's own `time` and `conditions` are also satisfied. If a module is
inactive, none of its threads are started.

[`ThreadManager`](../../snark/src/main/java/org/enoch/snark/instance/si/ThreadManager.java)
reconciles database-backed threads at startup and periodically thereafter. It
does not execute a thread named `main`. Changes to a module or thread cause
eligible managed threads to be restarted; inactive or removed threads are
stopped. The worker thread base class is
[`AbstractThread`](../../snark/src/main/java/org/enoch/snark/instance/si/module/AbstractThread.java).

Module-default resolution and thread lifecycle are separate responsibilities.
`ThreadManager` evaluates activation settings and starts threads from database
entities; it does not merge config rows into those entities. Module-aware
thread implementations load their module's `main` config rows first and then
their own thread config rows, so a thread-specific value overrides a matching
module default. Specialized thread types can define their own loading behavior.
See [Thread system](../architecture/Thread%20system.md) for this boundary and
the lifecycle details.

## Related documentation

- [ConfigService domain](ConfigService.md) documents module, thread, and
  configuration management operations.
- [Thread system](../architecture/Thread%20system.md) documents thread
  execution, configuration sources, and runtime lifecycle.
