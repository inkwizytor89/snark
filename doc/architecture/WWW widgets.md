# Conductor WWW widgets

The conductor provides a `/widgets` page for interactively testing its web
widgets independently of the main application views. Each widget can have its
own section on this page. The page is implemented in
[`widgets.html`](../../conductor/src/main/resources/static/widgets.html) and
[`widgets-page.js`](../../conductor/src/main/resources/static/js/widgets-page.js).

## TimeSchedulerWidget

[`TimeSchedulerWidget`](../../conductor/src/main/resources/static/js/widgets/TimeSchedulerWidget.js)
manages a mode (`on`, `off`, or an empty string) and a time plan string. Create
it without an argument to start in `off` mode with an empty plan. A string
argument beginning with `on` or `off` sets that mode and uses the remaining
text as the plan; otherwise the mode is empty and the entire string is the
plan. The constructor also accepts `{ mode, timePlan }` to specify the fields
directly. Append its `element` to the page and use `getValue()` to obtain the
literal concatenation of the mode and plan.

The ON and OFF buttons select their corresponding modes while preserving the
plan. The middle button displays the plan and opens a dialog for editing it;
confirming selects the plan mode and canceling leaves both fields unchanged.
The widget emits a bubbling `change` event when either field changes.

On `/widgets`, the TimeSchedulerWidget section displays the current `getValue()`
result and provides a text field and button to create a fresh widget from a
specified string.
