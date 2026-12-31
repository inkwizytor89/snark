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
| `driver` | Path to the ChromeDriver executable. |
| `browser_backend` | `selenium` (default) or `playwright` (experimental and unverified against the game). |
| `headless` | `true` or `false`; controls the experimental Playwright browser, default `false`. |
| `restart_duration` | Session lifetime before the consumer restarts; defaults to `300S`. |

The experimental Playwright backend requires a separately installed Chromium
matching the Playwright version. It does not use `driver`. Login, page
readiness, command effects and reconnects have not been verified in a real
browser; it is not a production-ready replacement. It rejects a missing attack
indicator rather than assuming that no attack is present.

The shared game-state reader requires valid technology levels. It reads a
numeric level from the displayed text or its `data-value` attribute and
propagates missing or invalid values instead of treating them as zero. It reads
each group of facility, research, resource production, lifeform, fleet, and
defense values before updating the corresponding model fields. This does not
guarantee that the game page was fully loaded or that values came from a
consistent browser snapshot; real-browser validation is still required.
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
consumer.driver=chromedriver.exe
consumer.restart_duration=8M
```

The example settings come from
[template-properties/global.properties](../../../conductor/src/main/resources/template-properties/global.properties).
