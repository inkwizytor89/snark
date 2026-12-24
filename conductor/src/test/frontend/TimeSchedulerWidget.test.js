(() => {
    function assert(condition, message) {
        if (!condition) throw new Error(message);
    }

    try {
        const plan = '09:20?8M-09:39;10:20?8M-10:39;14:20?8M-14:39';
        const widget = new TimeSchedulerWidget({ mode: 'on', timePlan: plan });
        const other = new TimeSchedulerWidget();
        document.body.append(widget.element, other.element);
        const on = widget.element.querySelector('[data-mode="on"]');
        const schedule = widget.element.querySelector('[data-mode=""]');
        const off = widget.element.querySelector('[data-mode="off"]');
        const dialog = widget.element.querySelector('dialog');
        const input = dialog.querySelector('input');
        const form = dialog.querySelector('form');
        let changes = 0;
        widget.element.addEventListener('change', () => changes++);

        assert(widget.getValue() === 'on' + plan, 'Initial value must concatenate mode and plan');
        assert(on.getAttribute('aria-pressed') === 'true', 'ON must initially be active');
        assert(schedule.textContent === plan, 'The schedule button must display the plan');
        off.click();
        assert(widget.getValue() === 'off' + plan && changes === 1, 'OFF must preserve the plan');
        assert(off.classList.contains('is-active') && !on.classList.contains('is-active'), 'OFF must be active');
        off.click();
        assert(changes === 1, 'Selecting the current mode must not emit a change');

        schedule.click();
        assert(dialog.open && input.value === plan, 'The dialog must open with the stored plan');
        input.value = 'discarded';
        dialog.querySelector('[data-action="cancel"]').click();
        assert(!dialog.open && widget.getValue() === 'off' + plan && changes === 1, 'Cancel must preserve both fields');

        schedule.click();
        input.value = '<img src=x onerror=alert(1)>';
        form.requestSubmit();
        assert(!dialog.open && widget.getValue() === input.value, 'Confirm must select and store the plan');
        assert(schedule.getAttribute('aria-pressed') === 'true' && changes === 2, 'The plan must be active after confirmation');
        assert(schedule.textContent === input.value && !schedule.querySelector('img'), 'The plan must be displayed as text');
        assert(other.getValue() === 'off' && other.element.querySelector('[data-mode="off"]').classList.contains('is-active'),
            'Widget instances must have independent state');

        on.click();
        assert(widget.getValue() === 'on' + input.value && changes === 3, 'ON must preserve the edited plan');
        schedule.click();
        assert(input.value === '<img src=x onerror=alert(1)>', 'Reopening must restore the edited plan');
        dialog.close();

        for (const [value, mode, expectedPlan] of [
            ['on' + plan, 'on', plan],
            ['off' + plan, 'off', plan],
            [plan, '', plan],
            ['', '', ''],
            ['on', 'on', ''],
            ['off', 'off', ''],
            ['ON', '', 'ON']
        ]) {
            const initialized = new TimeSchedulerWidget(value);
            assert(initialized.getValue() === value, `The value "${value}" must round-trip`);
            assert(initialized.element.querySelector(`[data-mode="${mode}"]`).getAttribute('aria-pressed') === 'true',
                `The mode for "${value}" must be "${mode}"`);
            assert(initialized.element.querySelector('.time-scheduler-plan').textContent === (expectedPlan || 'TimePlan'),
                `The plan for "${value}" must exclude the mode prefix`);
        }

        let rejected = false;
        try {
            new TimeSchedulerWidget({ mode: 'invalid' });
        } catch (error) {
            rejected = error instanceof TypeError;
        }
        assert(rejected, 'Invalid modes must be rejected');
        document.body.dataset.testResult = 'pass';
    } catch (error) {
        document.body.dataset.testResult = 'fail';
        document.body.textContent = error.stack;
    }
})();
