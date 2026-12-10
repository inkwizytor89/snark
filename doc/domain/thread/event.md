# Event thread

The `event` thread is intended to track the number of relevant in-game events
and play a notification when that count increases.

## Configuration

| Key | Purpose |
| --- | --- |
| `elements` | Previously stored event count used as the comparison baseline; defaults to `0`. |

## Example

```properties
events.elements=0
events.time=on
```

**Current limitation:** event-count retrieval is not connected yet, so the
thread currently receives a constant zero and does not detect new events. The
example shows the configuration shape, not an operational event watcher.
