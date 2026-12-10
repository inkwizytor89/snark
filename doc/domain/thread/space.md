# Space thread

The `space` thread analyzes galaxy and system ranges, refreshes stale galaxy
data, and schedules follow-up galaxy-analysis commands. It can also use a
configured source colony and spy pattern when preparing those commands.

## Configuration

| Key | Purpose |
| --- | --- |
| `range` | Galaxy/system ranges to inspect. |
| `coordinate` | Center coordinate for a custom galaxy/system slice. |
| `galaxy_max` / `system_max` | Maximum galaxy and system indexes to include. |
| `wrap_system` | Whether system indexes wrap past the configured maximum. |
| `expired_time` | Age after which stored system data is considered stale. |
| `spy_coordinate` / `spy_pattern` | Source coordinate and matching pattern used for spy positions. |

## Example

```properties
space.time=on
space.range=7:230-280;6:30-120
space.command_limit=100
space.wrap_system=true
space.expired_time=P14D
space.pause=20M?10M
```

See [template-properties/space.properties](../../../conductor/src/main/resources/template-properties/space.properties)
for other range and coordinate examples.
