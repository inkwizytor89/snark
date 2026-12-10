# Hunting thread

The `hunting` thread is intended to monitor active players and prioritize
potential hunt targets using high-score information.

## Configuration

There are no thread-specific configuration entries yet. The thread can still
have common activation settings such as `time` and `pause`.

## Example

```properties
hunting.time=on
hunting.pause=10S
```

**Current limitation:** target discovery and high-score refresh are not
implemented yet, so enabling this thread does not currently perform hunting
actions.
