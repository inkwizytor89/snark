# Defense thread

The `defense` thread watches for hostile fleets approaching colonies. It can
play an alarm and schedule local defensive or fleet-retreat actions based on
the detected threat.

## Configuration

| Key | Purpose |
| --- | --- |
| `alarm` | Sound file played when an approaching hostile fleet is detected. |
| `limit` | Maximum defensive actions before the thread pauses; defaults to `3000`. |
| `recall` | Delay used for retreat fleets; when omitted, a randomized delay is used. |
| `example_time` | Sample time used in defensive calculations and tests. |
| `example_coordinate` | Example colony coordinate. |
| `example_attacker_coordinate` | Example attacker coordinate. |

The `example_*` values are illustrative inputs, not target-selection rules.

## Example

```properties
defense.time=on
defense.alarm=sounds/alarm.wav
defense.limit=3000
defense.recall=20M?10M
```

These settings are based on
[template-properties/global.properties](../../../conductor/src/main/resources/template-properties/global.properties).
