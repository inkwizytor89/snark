# Update thread

The `update` thread keeps shared game state current for other threads. It
refreshes navigator and colony information, polls completed fleet movements,
tracks fleet events, and periodically queues message processing for new spy
reports.

## Configuration

| Key | Purpose |
| --- | --- |
| `refresh` | Interval for refreshing navigator and colony state; defaults to `12M`. |
| `check_spy_reports_duration` | Interval between checks for new spy reports and message processing; defaults to `2M`. |

## Example

```properties
update.time=on
update.refresh=6M?3M
```

See [template-properties/global.properties](../../../conductor/src/main/resources/template-properties/global.properties)
for an example used with other supporting threads.
