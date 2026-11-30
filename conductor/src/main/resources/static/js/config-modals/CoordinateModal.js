window.CoordinateModal = (() => {
    let activeContext = null;

    function showFeedback(message = '') {
        const feedback = document.getElementById('configCoordinateModalFeedback');
        feedback.hidden = !message;
        feedback.textContent = message;
        feedback.className = message ? 'config-feedback is-error' : 'config-feedback';
    }

    async function loadFunctions(instanceId) {
        const select = document.getElementById('configCoordinateFunctionSelect');
        select.innerHTML = '<option value="">Loading functions...</option>'; 
        select.disabled = true;
        showFeedback();

        if (!instanceId) {
            showFeedback('Instance is required to load coordinate functions.');
            select.innerHTML = '<option value="">No functions available</option>';
            return;
        }

        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(instanceId)}/coordinate-functions`);
            if (!response.ok) {
                const payload = await response.json().catch(() => ({}));
                throw new Error(payload.error || `Failed to load coordinate functions (${response.status})`);
            }
            const payload = await response.json();
            const functions = Array.isArray(payload.functions) ? payload.functions : [];
            select.innerHTML = '<option value="">Select function...</option>'
                + functions.map((name) => `<option value="${String(name).replace(/&/g, '&amp;').replace(/"/g, '&quot;')}">${String(name)}</option>`).join('');
            select.disabled = false;
        } catch (error) {
            showFeedback(error.message);
            select.innerHTML = '<option value="">No functions available</option>';
        }
    }

    function open(context) {
        activeContext = context;
        const modal = document.getElementById('configCoordinateModal');
        const input = document.getElementById('configCoordinateModalInput');
        document.getElementById('configCoordinateModalTitle').textContent = `${context.key || 'Coordinate configuration'} - ${context.typeLabel || 'Coordinate'}`;
        input.value = context.value ?? '';
        modal.hidden = false;
        loadFunctions(context.instanceId);
        requestAnimationFrame(() => input.focus());
    }

    function close() {
        activeContext = null;
        document.getElementById('configCoordinateModal').hidden = true;
        showFeedback();
    }

    function submit() {
        if (activeContext) {
            activeContext.onConfirm(document.getElementById('configCoordinateModalInput').value);
        }
        close();
    }

    document.addEventListener('DOMContentLoaded', () => {
        document.getElementById('cancelConfigCoordinateModalBtn').addEventListener('click', close);
        document.getElementById('configCoordinateModalForm').addEventListener('submit', (event) => {
            
            event.preventDefault();
            submit();
        });
        document.getElementById('configCoordinateModal').addEventListener('click', (event) => {
            if (event.target === event.currentTarget) close();
        });
        document.getElementById('configCoordinateFunctionSelect').addEventListener('change', (event) => {
            if (event.target.value) {
                document.getElementById('configCoordinateModalInput').value = `#${event.target.value}()`;
            }
        });
    });

    return { open, close };
})();
