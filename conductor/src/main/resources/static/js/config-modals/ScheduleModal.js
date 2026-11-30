window.ScheduleModal = (() => {
    function open(context) {
        window.StringModal.open({
            ...context,
            typeLabel: context.typeLabel || 'Schedule'
        });
    }

    function close() {
        window.StringModal.close();
    }

    return { open, close };
})();
