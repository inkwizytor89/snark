# Define thread

The `define` thread evaluates each configured thread entry as an expression
and saves the result under that entry's key in the cache. Other configurations
can then refer to the cached value, for example with `#cache_key('fly_points')`.
List results are stored as semicolon-separated values unless the expression
explicitly serializes the result as JSON with `#toJson(...)`.

## Configuration

`strategy` controls how empty results are handled. The default `not_null`
strategy leaves the previous cached value unchanged when an expression produces
an empty result. Other entries in the thread configuration are treated as
expression inputs and their keys become cache keys.

## Example

The template's `define` thread sets a cached value and uses a regular config
entry as the expression input:

```properties
define.time=on
define.strategy=not_null
define.transporterSmall=-1
define.friendlyFleet=#toJson(#eventFleetFilter({isHostile: false, countGreaterThan: 100000, arrivalTimeGreaterThan: '40M', arrivalTimeLessThan: '1H'}))
```

Other threads can read a named cached entry; for example, the `swarn` template
uses `#cache_key('swarm_nest')` for its source coordinate. See
[template-properties/global.properties](../../../conductor/src/main/resources/template-properties/global.properties)
and [template-properties/swarn.properties](../../../conductor/src/main/resources/template-properties/swarn.properties).

The `friendlyFleet` cache value is a JSON array, including `[]` when no fleets
match. Each object contains the event-fleet fields such as `isHostile`,
`arrivalTime`, `detailsFleet`, and destination/origin coordinates.
