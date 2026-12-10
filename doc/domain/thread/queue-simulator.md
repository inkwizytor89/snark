# Queue simulator thread

The `queue-simulator` thread consumes queued commands locally and records them
as processed without opening a browser or sending network requests. It is
intended for exercising command queues without carrying out game actions.

## Configuration

There are no thread-specific configuration entries. Configure the thread type
as `queue-simulator`; common settings such as `time` and `pause` remain
available.

## Example

```properties
test.simulation.type=queue-simulator
test.simulation.time=on
test.simulation.pause=1S
```

Use a separate test module so the simulator does not replace the real
`consumer` responsible for browser-backed command execution.
