# Update thread

The `update` thread keeps shared game state current for other threads. It
refreshes navigator and colony information, polls completed fleet movements,
tracks fleet events, and periodically queues message processing for new spy
reports. It also periodically refreshes the empire overview to update stored
resources, buildings, defenses, ships, lifeform buildings, and player research.

## Configuration

| Key | Purpose |
| --- | --- |
| `refresh` | Interval for refreshing navigator and colony state; defaults to `12M`. |
| `check_spy_reports_duration` | Interval between checks for new spy reports and message processing; defaults to `2M`. |
| `empire_load_duration` | Interval between full planet and moon empire refreshes; defaults to `30M`. |

## Example

```properties
update.time=on
update.refresh=6M?3M
update.empire_load_duration=30M
```

See [template-properties/global.properties](../../../conductor/src/main/resources/template-properties/global.properties)
for an example used with other supporting threads.
