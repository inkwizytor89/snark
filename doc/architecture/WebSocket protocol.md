# Conductor-worker WebSocket protocol

The conductor is the WebSocket server at `/ws`; each snark instance is a client. Managed snark processes connect to `ws://localhost:{server.port}/ws`, using the conductor's configured server port. The `common` module's `CommandMessage` is the envelope used in both directions.

External command interfaces belong to the conductor. Discord bot behavior, including outbound instance status notifications, is documented in [Discord commands and Gemini](Discord%20commands%20and%20Gemini.md). Discord notifications are produced by the conductor and do not change this worker WebSocket protocol.

## Envelope

Every message is a JSON object with these fields:

| Field | Meaning |
|---|---|
| `id` | Unique message ID. A response copies the request ID. |
| `type` | Exact, case-sensitive message type such as `request:status`. |
| `from` | Sender identity: `conductor` or the registered instance ID. |
| `to` | Intended recipient identity. |
| `timestamp` | Unix epoch time in milliseconds when the sender created the message. |
| `status` | Numeric outcome: `100` for a request, `200` for success, or `4xx` for an error. |
| `payload` | Message-specific JSON object. |
| `error` | Human-readable error for an `error:*` response; otherwise `null`. |
| `metadata` | Optional message-specific metadata. |

Do not move message-specific fields to the envelope, infer a message type from its payload, or reply to a response. Requests receive exactly one correlated response; unsolicited updates must have their own documented message type. Worker-originated messages are limited to 16 KiB UTF-8. Snark refuses to send larger messages; the conductor's WebSocket text buffer is configured to 64 KiB and its handler rejects messages over the 16 KiB application limit.

## Registration

After the WebSocket handshake, snark sends:

```json
{
  "id": "unique-id",
  "type": "request:register",
  "from": "server#account",
  "to": "conductor",
  "timestamp": 0,
  "status": 100,
  "payload": {
    "instanceId": "server#account",
    "version": "0.3.0-SNAPSHOT",
    "hostname": "worker-host"
  },
  "error": null,
  "metadata": null
}
```

`id` is required and `status` must be `100`. `from` and `payload.instanceId` must be non-empty and identical, and `to` must be `conductor`. The conductor associates that instance ID with the current WebSocket session and returns `response:register` with the same `id`, `from: "conductor"`, `to` set to the instance ID, `status: 200`, and `payload.registered: true`. Invalid registration receives a correlated `error:register` response and must not register the session; a registration without an ID is rejected by closing the session because it cannot be correlated. Snark handles status requests only after receiving the correlated successful registration response. The conductor must not consider a worker online merely because the WebSocket handshake succeeded.

## Status summary and updates

The conductor may send `request:status` with a unique ID, `from: "conductor"`, `to` set to the registered instance ID, and `status: 100`. Snark responds with a compact `response:status`, copying the request ID, setting `from` to its own instance ID, and `to` to the request sender. The response payload is an object with:

| Field | Meaning |
|---|---|
| `instanceId` | The responding instance ID. |
| `state` | Worker state; for normal updates it is normally `running`, while a lobby-wait pause is reported as `logged_out` together with a retry timestamp. |
| `revision` | Monotonically increasing status revision for this worker process. |
| `serverStatus` | Bounded summary containing Navigator status, active threads, command deque, and notifications. It contains no planet or moon data. |
| `hostname` | Worker host name. |
| `version` | Worker version. |

After a successful registration acknowledgement, and every 10 seconds while connected, snark sends an unsolicited `update:status` message. It uses a unique message ID, `from` set to its registered instance ID, `to: "conductor"`, and `status: 200`. Its payload has the same summary fields as `response:status`, including the revision. The conductor accepts the update only from the currently registered session for the matching identity, and applies strictly newer revisions. It updates the status freshness timestamp on each accepted update. Snark skips a periodic update when its WebSocket outbound queue already contains at least 16 KiB; the next scheduled update carries the current summary instead.

The summary contains `navigatorStatus`, `activeThreads`, `commandDeque`, and `notifications`; its `coordinates` field is `null`. `navigatorStatus` contains `fleetStatus` and `lastUpdate` (an ISO-8601 local date-time). Snark does not query colony data to build a standard status summary. To bound summaries, snark includes at most 32 active thread names (each at most 40 characters), at most 512 characters of notification text, a 256-character command queue, and a 128-character fleet status.

## Graceful stop

When stopping a registered worker, the conductor sends a correlated `request:stop` with the standard request envelope. Snark responds with `response:stop` and payload `{"accepted": true}`, explicitly closes the consumer's ChromeDriver browser, then closes its Spring application context before exiting. If the worker is disconnected or does not exit within the conductor's graceful-stop timeout, the conductor falls back to terminating the process.

When the conductor's application context shuts down, it sends `request:stop` to every currently managed worker process, whether it was started by an automatic schedule or manually. It sends the requests to all workers before waiting for exits, then applies the same timeout and forced-termination fallback used for an individual stop. Automatic restarts are disabled once conductor shutdown begins.

## Restart-required event

When snark encounters a fatal runtime condition that requires a fresh process, it sends an unsolicited `event:restart-required` message on its registered WebSocket session. The message has a unique `id`, `from` set to the instance ID, `to: "conductor"`, `status: 200`, and a payload containing a non-empty `reason`. The conductor accepts it only from the active session registered for that instance, marks it `stopping`, then stops the tracked worker process, forcibly terminating it if needed. It marks the instance `starting` and relaunches the same profile after a one-second delay; the instance becomes `running` after the new worker connects and sends status. This event is not a request and receives no response. A worker waiting through the configured lobby pause must not send this event; its process and registered WebSocket remain healthy.

## Logged-out / lobby waiting event

When the current game window returns to the lobby and the worker is pausing before attempting the next resume, it sends an unsolicited `event:logged-out` message on its active WebSocket session. The payload contains `state: "logged_out"` and `retryAt` with the next retry time in `HH:mm:ss` format. The conductor treats this as a waiting state rather than as `stopped`; it keeps the instance alive and shows the retry time in the status message. Once the wait is over and `GISession.start()` is triggered again, the worker emits a normal `starting` update and then proceeds to `running` once the first live status arrives. This means the lifecycle order is `logged_out` -> `starting` -> `running`.

## Paginated colony details

The coordinates tab displays all planets and moons by requesting colony data on demand, only after the user clicks its load/refresh action. The conductor makes one or more bounded `request:status:details` requests to retrieve the full inventory. Each request uses the standard request envelope and a payload of `{"offset": 0, "limit": 25}`. `offset` must be non-negative and `limit` must be between 1 and 25. Snark returns the correlated `response:status:details` with payload fields `instanceId` and `details`. `details` contains `offset`, `limit`, `total`, `planetCount`, `moonCount`, and `colonies`. A page contains at most the requested number of colony objects, each with coordinate, resources, energy, and ship counts. Invalid ranges receive `error:status:details`; a page-generation failure receives the same error type with status `500`.

The conductor exposes this request through `GET /api/instances/{id}/status/colonies?offset=0&limit=25`. The HTTP request waits up to five seconds for its correlated response. Invalid ranges return `400`; offline workers return `409`; a response timeout returns `504`.

During rolling upgrades, the conductor continues to accept the previous `payload.message` string only in a correlated `response:status` and exposes it as the Navigator fleet status. The conductor accepts status responses only when the response ID matches an outstanding request for the same registered session, the response comes from that session, and `to` is `conductor`. Missing or malformed status data is not a successful status update. Unsolicited updates do not answer requests and do not weaken request/response correlation.

## Managed thread configurations

The conductor requests live configuration values for currently managed threads with `request:thread:configurations`. The request uses the standard envelope with an empty object payload. Snark responds with the correlated `response:thread:configurations`; its payload contains `instanceId` and `definitions`, where `definitions` is the `ThreadManager.managedDefinitions()` list. Each definition includes the entity fields, including `time`, `pause`, `commandLimit`, and `conditions`, plus configuration entries with their current runtime values. The payload also contains `modules`, a list of module entities with `time`, `conditions`, timestamps, and editable `time`/`conditions` config entries. The `configs` list starts with `time`, `pause`, `command_limit`, and `conditions` entries sourced from `ThreadEntity`, followed by the thread-specific entries. If the worker cannot produce the list, it returns `error:thread:configurations`.

The conductor exposes this request through `GET /api/instances/{id}/thread-configurations`. The GUI's Configs refresh action requests these live definitions and displays their configuration entries; opening the tab still loads the stored configuration list. Discord `status thread` requests the same data but renders a compact summary and hides login, password, hash, token, URL, secret, and credential values. The HTTP request waits up to five seconds; offline workers return `409`, request timeouts return `504`, and worker or malformed-response errors return `502`. The worker response must fit the 16 KiB WebSocket application limit.

The Overview tab's Management Threads section refreshes live runtime state through `GET /api/instances/{id}/managed-threads`. The conductor requests `GET /api/internal/configurations/managed-threads?instanceId={id}` from the worker over REST. The response is a list of shared `ManagedThread` objects containing the `ThreadManager.managedThreads` key as `name`, the thread's current state description, and its active configuration parameters as a string map. Thread parameters are derived from the runtime `ThreadConfig` values. The UI shows each name and description in a collapsed entry and reveals its parameter keys and values when expanded; this is loaded only on demand.

Module settings use `request:module:set` with a `ConfigEntry` payload and support only `time` and `conditions` keys. Success returns `response:module:set` with the updated module definition; invalid or failed requests return `error:module:set`. The GUI uses this protocol when editing module settings.

Discord `set config <module>.<thread>.<key> = <value>` sends a one-element `ConfigEntry` list with `request:config:set`. Snark validates each entry, converts it to a `ConfigTerm`, and applies it with `ConfigService.updateThreads`; success returns the correlated `response:config:set` with the updated entries, while invalid or failed requests return `error:config:set`. Configuration values are redacted from conductor Discord command logs.

## Compatibility and tests

Message type names, identity locations, response correlation, revision ordering, frame and page limits, and payload schemas are protocol requirements. Changes must update both producer and consumer in the same change and include tests that assert serialized message shape and handling on the receiving side. Do not preserve competing aliases such as `REGISTER` alongside `request:register`; an alternate format requires an explicit versioned migration.
