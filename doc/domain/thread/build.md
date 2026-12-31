# Build thread

The `build` thread follows a build list on selected planets or moons. It checks
what can be built next and, when enabled, can arrange resource transport from
nearby colonies before placing a build order.

The thread refreshes selected colony data on each iteration while retaining
the build-list progress for colonies that remain selected. Changes to a
colony's building levels are therefore considered on subsequent iterations;
colonies no longer selected are removed from the current plan.

After a build attempt, the consumer refreshes the queue associated with the
requested technology. It schedules a page refresh for colony technologies, or
a research refresh for research, using the observed queue duration when
available. Browser actions and queue readiness still require validation against
the game.

## Configuration

| Key | Purpose |
| --- | --- |
| `list` | Build sequence to apply, such as `small`, `base`, or a named sequence. |
| `source` | Coordinate expression selecting colonies; defaults to planets. |
| `swap_transport` | Whether to transport missing resources before building; defaults to `true`. |
| `leave_planet_resources` | Resources to retain on each planet while planning. |
| `leave_moon_resources` | Resources to retain on each moon while planning. |

Build-list values and resource expressions depend on the configured game data.
Common thread activation settings such as `time` and `pause` are described in
[the configuration guide](../Configs.md).

## Example

This example applies a build sequence to planets during a scheduled window:

```properties
build_planet.time=03:32-18:00
build_planet.list=base;mines_38_32_34_32_20
build_planet.source=#all_planets()
```

The repository example is [template-properties/build.properties](../../../conductor/src/main/resources/template-properties/build.properties).
