window.DurationModal = (() => {
    function open(context) {
        window.StringModal.open({
            ...context,
            typeLabel: context.typeLabel || 'Duration'
        });
    }

    function close() {
        window.StringModal.close();
    }

    return { open, close };
})();
