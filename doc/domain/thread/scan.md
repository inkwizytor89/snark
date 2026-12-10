# Scan thread

The `scan` thread is intended to find targets that have not yet been scanned
inside a configured coordinate range or exploration area, then prepare them
for follow-up actions.

## Configuration

| Key | Purpose |
| --- | --- |
| `coordinate` | Origin coordinate for the scan range. |
| `range` | Radius around the configured coordinate or system. |
| `exploration_area` | System area selected for discovery scans. |

## Example

```properties
discovery.time=on
discovery.coordinate=p[2:4:7]
discovery.range=10
```

**Current limitation:** the target selection is present, but the scan action
is not implemented yet; the thread currently stops with an implementation
error when it reaches a target to process.
