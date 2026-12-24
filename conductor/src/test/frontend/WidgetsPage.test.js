(() => {
    function assert(condition, message) {
        if (!condition) throw new Error(message);
    }

    try {
        const container = document.getElementById('timeSchedulerWidget');
        const output = document.getElementById('timeSchedulerValue');
        const input = document.getElementById('timeSchedulerInput');
        const form = document.getElementById('timeSchedulerForm');
        assert(output.textContent === 'off', 'The initial widget must be off');

        container.querySelector('[data-mode="on"]').click();
        assert(output.textContent === 'on', 'The output must update on mode changes');

        input.value = 'off09:20-09:39';
        const oldWidget = container.firstElementChild;
        form.requestSubmit();
        assert(container.firstElementChild !== oldWidget, 'Submitting must replace the widget');
        assert(output.textContent === input.value, 'The output must show the initialized value');
        assert(container.querySelector('[data-mode="off"]').getAttribute('aria-pressed') === 'true',
            'The initialized widget must select OFF');
        container.querySelector('[data-mode="on"]').click();
        assert(output.textContent === 'on09:20-09:39', 'Mode changes must retain the initialized plan');

        input.value = '';
        form.requestSubmit();
        assert(output.textContent === '', 'An explicit empty value must remain empty');
        assert(container.querySelector('[data-mode=""]').getAttribute('aria-pressed') === 'true',
            'An explicit empty value must select the plan');

        const planButton = container.querySelector('[data-mode=""]');
        planButton.click();
        const dialog = container.querySelector('dialog');
        dialog.querySelector('input').value = '10:00-11:00';
        dialog.querySelector('form').requestSubmit();
        assert(output.textContent === '10:00-11:00', 'Confirming a plan must update the output');
        document.body.dataset.testResult = 'pass';
    } catch (error) {
        document.body.dataset.testResult = 'fail';
        document.body.textContent = error.stack;
    }
})();
