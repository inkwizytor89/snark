# Fleet thread

The `fleet` thread builds fleet plans and schedules dispatches from a selected
source to a target. A plan can specify a mission, ship waves, resources, speed,
route, recall delay, queue priority, and conditions that must pass before it
runs.

## Configuration

| Key | Purpose |
| --- | --- |
| `source` / `target` | Coordinate expressions selecting origin colonies and destinations. |
| `mission` | Fleet mission; defaults to `STATIONED`. |
| `ships_wave` / `leave_ships_wave` | Ships to send in each wave and ships to leave at the origin. |
| `resources` / `leave_resources` | Resources to send and resources to retain at the origin. |
| `speed`, `trip`, `recall` | Dispatch speed, route expression, and recall delay. |
| `start_conditions` | Conditions that must pass before the plan runs. |
| `dry_run` | Simulates dispatch planning without sending; defaults to `false`. |
| `queue` | Command queue priority; defaults to `NORMAL`. |
| `expired_time` | Blocking window used to avoid duplicate dispatches. |

An empty `source` defaults to planets. See [Fleet domain](../Ships.md) for
fleet and ship-map notation and [Expression functions](../Expression.md) for
coordinate expressions and conditions.

## Example

This example moves a fleet to a computed destination while retaining ships at
the source:

```properties
sleep.time=on
sleep.source=#fly_points
sleep.target=#next(#source, #fly_points)
sleep.mission=STATIONED
sleep.ships_wave=espionageProbe:all
sleep.leave_ships_wave=espionageProbe:1000
sleep.resources=all
sleep.speed=30
sleep.pause=1M
```

The complete example is in
[template-properties/sleep.properties](../../../conductor/src/main/resources/template-properties/sleep.properties).
