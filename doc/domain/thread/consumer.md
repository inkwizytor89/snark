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
| `restart_duration` | Session lifetime before the consumer restarts; defaults to `300S`. |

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
