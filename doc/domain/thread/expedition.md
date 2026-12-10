# Expedition thread

The `expedition` thread chooses a source colony and plans expedition fleets
using the configured ship composition. It can offset the target system and
selects another source when expedition slots or ships are unavailable.

## Configuration

| Key | Purpose |
| --- | --- |
| `source` | Coordinate expression selecting colonies eligible to send expeditions. |
| `ships` | Required ship composition; defaults to `explorer:1,transporterLarge:2500,battleship:1`. |
| `system_shift` | System offset applied to the expedition target; defaults to `0`. |

## Example

```properties
expedition_night.time=00:00-05:59
expedition_night.source=#all_moons()
expedition_night.ships=transporterLarge:2511,explorer:1
expedition_night.system_shift=2
expedition_night.pause=10S
```

See [template-properties/expedition.properties](../../../conductor/src/main/resources/template-properties/expedition.properties)
for additional time windows and ship compositions.
