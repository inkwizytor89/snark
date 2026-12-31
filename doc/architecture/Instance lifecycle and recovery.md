# Instance lifecycle and recovery

The conductor owns the process lifecycle of each configured snark instance. Snark loads its behavior from the instance properties file, starts the configured threads, and keeps its worker process and WebSocket connection active while those threads run.

## Startup and normal work

The conductor applies each profile's `auto-start` schedule at startup, after an Overview widget update, and every minute. The default `off` disables automatic schedule control without stopping a running instance; explicit starts and stops remain available. An enabled schedule starts and stops instances as its intervals change. A manual stop while a schedule is enabled may be followed by an automatic restart. Existing profiles migrate the old `time` value to `auto-start` when loaded. The conductor also tracks instances started explicitly through its API or CLI. The GUI reports `starting` from process launch until the worker connects and sends its first status; only then does it report `running`. When shutdown is requested, it immediately shows `stopping` until the process exits, then `stopped`. If shutdown fails, it reports the error and restores the observed state. A worker that has returned to the lobby but remains alive is shown as `logged_out`; this is a waiting state, not a stopped process. A previously registered worker whose WebSocket disconnects is shown as `disconnected`, and a process that is truly no longer managed is shown as `stopped`. `stopped` is intentionally reserved for explicit shutdown semantics and is not used for the lobby retry pause. Snark loads the configured properties and starts the corresponding threads. `ConsumerThread` owns the command deque and browser session.

The consumer opens the configured game server and tracks its page. A healthy session requires the browser and that page to remain available. Closing the game window is a fatal worker condition; snark closes its application context and stops rather than silently creating a replacement browser or continuing with a different tab.

When a managed consumer stops, its owner thread closes the browser in its final cleanup. The thread manager requests a stop and interruption, then waits up to five seconds before destroying the Spring bean. Interruption is coordinated with cleanup so that Playwright can close its resources on the owner thread; any existing interrupt status is restored afterward. If the thread does not finish, the manager retains its runtime and does not start a replacement for it. A shutdown initiated by the consumer itself is coordinated on a separate thread so it does not wait for its own termination. Browser cleanup errors are logged; a completed thread does not prove that the browser process exited successfully.

The consumer uses Playwright; configurations explicitly selecting `selenium`
must be changed to `playwright`. The Playwright factory creates a separate
browser context per session and requires
session access and cleanup on its creating thread. Its startup disables
automatic browser downloads; a matching Chromium installation must be prepared
separately before it can be used. Lobby operations submit credentials, manage
lobby cookies, and capture the server popup while checking its expected origin.
The experimental
authentication flow checks the account page and token and retries up to three
times. It assumes login leaves the sign-in URL; that assumption is not verified
against the real site. The consumer invokes this flow, reconnects on a lobby
return and closes the session on its own thread. An isolated real-browser
fixture covers synthetic login, reads and actions and starts and stops a
consumer through the thread manager with mocked dependencies. Real-game
selectors, reconnection and the complete worker process lifecycle remain unverified. The
Playwright path is not production-ready.

## Lobby pause and session restart

When the active game window returns to the lobby, `ConsumerThread` pauses for the configured `restart_duration`, then reopens the lobby and starts a new server session. This pause is local to the consumer thread: the worker process and its WebSocket client remain active, and the worker continues sending status updates. When the worker detects a lobby return, it sends an `event:logged-out` message containing `state: "logged_out"` and a retry timestamp such as `Retry at HH:mm:ss`. The conductor interprets this as a waiting state and must not treat a live process with a registered WebSocket as stopped just because the consumer is waiting in the lobby. The `stopped` state is reserved for a future explicit processing stop, not for this temporary lobby wait.

## Failure recovery

If the browser or the recorded server window becomes unavailable, snark closes its application context and exits with a failure code. Core stops its configured threads and their executors during shutdown. The conductor supervises each managed instance:

- If the worker process exits, the conductor starts a fresh process using the same profile and properties.
- If snark detects a fatal condition such as losing its browser window, it sends `event:restart-required` over its currently registered WebSocket session, including a reason. The conductor accepts the event only from that instance's active session, marks it `stopping`, stops the tracked process (forcibly if graceful termination times out), marks it `starting`, waits one second, and launches the same profile again. Once the new worker connects and sends status, it is `running`. This lets recovery proceed even if worker shutdown is blocked.
- If the worker has registered before but remains disconnected beyond `conductor.worker-disconnect-timeout` (default `30000` milliseconds), the conductor stops the process, forcibly terminates it if needed, and starts it again.
- The supervisor checks at `conductor.instances-monitor-interval` (default `5000` milliseconds). These settings can be overridden in conductor configuration.
- An explicit stop removes the instance from recovery supervision. An enabled schedule can start it again on its next evaluation.

This keeps browser-session recovery at the process boundary: the consumer does not recover from a lost server window, and the conductor restarts the full worker from its configured startup state.

## Related implementation

- [`ProcessService`](../../conductor/src/main/java/org/enoch/conductor/process/ProcessService.java) supervises managed worker processes.
- [`ConsumerThread`](../../snark/src/main/java/org/enoch/snark/instance/si/module/consumer/ConsumerThread.java) owns command execution and browser-loss handling.
- [`PlaywrightGameSession`](../../snark/src/main/java/org/enoch/snark/instance/si/module/consumer/gi/playwright/PlaywrightGameSession.java) manages the Playwright lobby, game page and reconnect pause.
- [WebSocket protocol](WebSocket%20protocol.md) describes worker registration and status updates.
