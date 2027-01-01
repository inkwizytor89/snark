# Snark

Snark is a multi-instance system for managing game automation. **Conductor**
starts and monitors instances; each **snark** worker runs one instance and
uses Playwright to interact with the game. The `common` module contains shared
contracts and utilities.

## Requirements

- Java 23 on both the build and runtime machines. Make sure `java` on `PATH`
  uses Java 23, including for worker processes launched by conductor.
- Maven 3.6+ to build the project and run the browser installation command
  below. Maven is not required to run the packaged applications.
- The Chromium version installed by the project's Playwright dependency, on
  every machine that runs a worker. Internet access is needed for installation
  and for connecting to the game.
- A writable directory for instance configuration, databases and logs. A
  graphical desktop is required for the default visible browser; use
  `consumer.headless=true` when running without one. Linux may also require
  additional system libraries for Chromium.

Check the installed tools with `java -version` and `mvn -version`. Chrome,
ChromeDriver and Selenium are not required.

## Build and install Chromium

From the repository root, using JDK 23:

```powershell
mvn -pl 'snark,conductor' -am -DskipTests install
$env:PLAYWRIGHT_SKIP_BROWSER_GC = "1"
mvn -pl snark exec:java '-Dexec.mainClass=com.microsoft.playwright.CLI' '-Dexec.args=install chromium'
```

The first command builds and installs the project modules into the local
Maven repository. The next commands install the Chromium version matching the
project's Playwright dependency. `PLAYWRIGHT_SKIP_BROWSER_GC` prevents the
installer from removing browser versions cached for other Playwright projects.
Both steps may download dependencies. The worker does not download Chromium at
startup; install it on the target machine under the account that runs the
worker. Repeat the browser installation when the project's Playwright version
changes.

On Linux or macOS, use `export PLAYWRIGHT_SKIP_BROWSER_GC=1` instead of the
PowerShell environment assignment. On Linux, missing system libraries must
also be installed; Playwright's `install-deps chromium` command can install
them on supported distributions with suitable administrator privileges.

## Run with conductor

The build produces runnable JARs in `conductor/target` and `snark/target`.
For example, from the repository root in PowerShell:

```powershell
java -jar .\conductor\target\conductor-0.3.0-SNAPSHOT.jar --worker=.\snark\target\snark-0.3.0-SNAPSHOT.jar
```

Use the actual JAR names if the project version changes. Conductor creates
the instance and template directories and launches the worker for each
instance. See the [conductor guide](conductor/README.md) for instance
creation, templates and startup options.

Configure the consumer with the account login, password and server session
hash using the instance configuration or properties file. Keep credentials
private and do not commit them. Playwright is the default backend; change an
existing `consumer.browser_backend=selenium` setting to `playwright`, or
remove it. Legacy `consumer.driver` settings are ignored.

Each instance uses its own local H2 database by default; no database server is
needed. An instance configured with `databaseName` uses PostgreSQL instead.
See the [consumer guide](doc/domain/thread/consumer.md) for configuration
details and known limitations.

## Run a worker directly

For a standalone worker, supply a properties file and optionally an H2
database path:

```powershell
java '-Dproperties=C:\path\to\server.properties' '-Ddatabase-file=C:\path\to\db\snark' -jar .\snark\target\snark-0.3.0-SNAPSHOT.jar
```

If `database-file` is omitted, the worker creates or opens a local `snark`
database in its working directory. Alternatively, `-Ddatabase-name=<name>`
selects PostgreSQL on `localhost:5432`; the current implementation uses
username `postgres` with an empty password.

Back up existing databases before migrating them. A Flyway checksum mismatch
in an existing database can prevent startup; do not repair or replace it
without first investigating the migration history.

## Testing status

Playwright has been exercised against synthetic local pages, not the live game.
Actual login, selectors, reconnection and command effects remain unverified.
Start manual checks with action-producing threads disabled, and supervise
fleet and other state-changing actions: a successful click does not necessarily
mean the game accepted the action.

## Documentation

Domain behavior and configuration are described in [doc/domain](doc/domain);
system design and runtime behavior are in [doc/architecture](doc/architecture).
The [consumer guide](doc/domain/thread/consumer.md) describes the Playwright
setup, browser options and current limitations in detail.
The [anomaly guide](doc/domain/thread/anomaly.md) describes the current
dispatch workflow and its reconciliation limitations.
