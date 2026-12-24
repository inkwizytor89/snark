(() => {
    const container = document.getElementById('timeSchedulerWidget');
    const output = document.getElementById('timeSchedulerValue');
    const input = document.getElementById('timeSchedulerInput');
    const form = document.getElementById('timeSchedulerForm');

    function createWidget(value) {
        const widget = new TimeSchedulerWidget(value);
        const updateValue = () => {
            output.textContent = widget.getValue();
        };
        widget.element.addEventListener('change', updateValue);
        container.replaceChildren(widget.element);
        updateValue();
    }

    form.addEventListener('submit', (event) => {
        event.preventDefault();
        createWidget(input.value);
    });

    createWidget();
})();
