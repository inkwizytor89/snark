# Consumer thread

The `consumer` thread maintains the browser-backed game session and processes
commands queued by other threads. It uses a browser driver to interact with the
game, so it is the execution side of automated fleet and page actions.

## Configuration

| Key | Purpose |
| --- | --- |
| `source` | Colony expression whose fleet-dispatch pages are opened when the session starts. |
| `login` / `password` | Credentials for the player session. Keep these private and out of shared templates. |
| `hash` | Identifier for the target server session. |
| `browser_backend` | `playwright` (default, unverified against the game). |
| `headless` | `true` or `false`; controls the Playwright browser, default `false`. |
| `restart_duration` | Session lifetime before the consumer restarts; defaults to `300S`. |

The Playwright backend requires a separately installed Chromium
matching the Playwright version. It does not use `driver`. A synthetic
real-browser fixture exercises consumer configuration, login, a game popup,
colony loading, resource and research reads, synthetic construction and
message actions, fleet event reading, fleet dispatch and recall, galaxy
analysis, spying, spy-report reading, and session shutdown.
Repositories and parts of the worker are mocked; the full worker lifecycle,
actual game compatibility, command effects and reconnects are unverified.
It is not a production-ready replacement. It rejects a missing attack
indicator rather than assuming that no attack is present.

To prepare it on Windows, use JDK 23 and run these commands from the repository
root. The commands may download Maven dependencies and the exec plugin; the
second also downloads the Chromium version required by the Playwright
dependency. These are environment setup steps, not application tests.

```powershell
mvn -pl snark -am -DskipTests install
$env:PLAYWRIGHT_SKIP_BROWSER_GC = "1"
mvn -pl snark exec:java '-Dexec.mainClass=com.microsoft.playwright.CLI' '-Dexec.args=install chromium'
```

The environment variable prevents Playwright from removing other cached
browser versions that may be used by other projects.

Playwright is selected when `consumer.browser_backend` is not configured.
Existing configurations explicitly set to `selenium` must be changed to
`playwright` or the consumer will fail to start with a configuration error.
The browser is visible by default; `consumer.headless=true` selects headless
mode. Existing `consumer.driver` settings are ignored.
In visible mode, Chromium starts maximized and the page viewport follows the
window size. When the lobby opens the game in a new tab, the consumer waits for
an open tab at the configured game-server origin, allowing intermediate
lobby/loading tabs to close during redirects. The lobby consent cookie is
added before the first lobby navigation and expires after 100 years. The
application does not install browser binaries at session startup.

`PlaywrightPreviewIT` is an opt-in synthetic browser test. Prepare Maven
dependencies and matching Chromium beforehand, then run it offline with JDK 23
in a network-isolated environment that leaves only loopback available, for
example a container started with `--network none`:

```powershell
mvn -o -pl snark -am '-Dtest=PlaywrightPreviewIT' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

The test checks enabled network interfaces and fails if a non-loopback
interface is active; use network isolation for the entire test and browser
processes, not only browser request interception. The fixture does not test
the real game or the full worker lifecycle. Synthetic action clicks do not
confirm that the real game accepted a fleet dispatch, recall or spy request,
or delivered a message. In particular, fleet dispatch currently proceeds when
no decision box appears; this is not confirmation of acceptance. An action
failure after an attempted click is not retried automatically, but this
protection is not durable across restarts or equivalent new commands.

The shared game-state reader requires valid technology levels. It reads a
numeric level from the displayed text or its `data-value` attribute and
propagates missing or invalid values instead of treating them as zero. It reads
each group of facility, research, resource production, lifeform, fleet, and
defense values before updating the corresponding model fields. This does not
guarantee that the game page was fully loaded or that values came from a
consistent browser snapshot; validation against the actual game is still required.
Opening a fleet-dispatch page also requires readable fleet and expedition slot
counts. Missing or invalid counts fail the command instead of silently reusing
older navigator values. If a refresh fails after a fleet action was attempted,
the existing unknown-outcome handling applies.
An active technology queue can block related construction or research; a
cleared or expired queue no longer blocks other technologies. Queue monitor
updates remain in memory and are not rolled back with the database transaction.
Fleet flight durations are parsed as elapsed time rather than time of day, so
durations over 24 hours can be used for follow-up scheduling. An unreadable
duration fails before dispatch instead of substituting an estimated value.

## Example

Use the actual account values locally; do not commit credentials:

```properties
consumer.time=on
consumer.source=#all_moons()
consumer.restart_duration=8M
```

The example settings come from
[template-properties/global.properties](../../../conductor/src/main/resources/template-properties/global.properties).
