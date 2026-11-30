window.ShipModal = (() => {
    const ships = [
        'fighterLight', 'fighterHeavy', 'cruiser', 'battleship', 'interceptor',
        'bomber', 'destroyer', 'deathstar', 'reaper', 'explorer',
        'transporterSmall', 'transporterLarge', 'colonyShip', 'recycler',
        'espionageProbe', 'solarSatellite'
    ];
    let activeContext = null;

    function parseValue(value) {
        const result = new Map();
        if (typeof value !== 'string') return result;
        value.split(',').forEach((entry) => {
            const separator = entry.indexOf(':');
            if (separator < 1) return;
            const name = entry.slice(0, separator).trim();
            const count = entry.slice(separator + 1).trim();
            if (ships.includes(name) && /^\d+$/.test(count) && Number(count) !== 0) {
                result.set(name, count);
            }
        });
        return result;
    }

    function open(context) {
        activeContext = context;
        const values = parseValue(context.value);
        document.getElementById('configShipModalTitle').textContent = `${context.key || 'Ship configuration'} - ${context.typeLabel || 'Ships'}`;
        const fields = document.getElementById('configShipModalFields');
        fields.replaceChildren();

        const names = document.createElement('div');
        names.className = 'config-ship-names';
        const counts = document.createElement('div');
        counts.className = 'config-ship-counts';

        ships.forEach((name) => {
            const label = document.createElement('div');
            label.className = 'config-ship-name';
            label.textContent = name;

            const input = document.createElement('input');
            input.type = 'text';
            input.inputMode = 'numeric';
            input.className = 'config-ship-count';
            input.dataset.ship = name;
            input.value = values.get(name) || '';
            input.addEventListener('input', () => input.setCustomValidity(''));

            names.append(label);
            counts.append(input);
        });

        fields.append(names, counts);

        document.getElementById('configShipModal').hidden = false;
        requestAnimationFrame(() => {
            const firstInput = fields.querySelector('input');
            if (firstInput) firstInput.focus();
        });
    }

    function close() {
        activeContext = null;
        document.getElementById('configShipModal').hidden = true;
    }

    function submit() {
        if (!activeContext) return;
        const entries = [];
        document.querySelectorAll('.config-ship-count').forEach((input) => {
            const count = input.value.trim();
            if (!count) return;
            if (!/^\d+$/.test(count)) {
                input.setCustomValidity('Enter a whole number without spaces.');
                input.reportValidity();
                throw new Error('Invalid ship count');
            }
            if (Number(count) === 0) return;
            entries.push(`${input.dataset.ship}:${count}`);
        });
        activeContext.onConfirm(entries.join(','));
        close();
    }

    document.addEventListener('DOMContentLoaded', () => {
        document.getElementById('cancelConfigShipModalBtn').addEventListener('click', close);
        document.getElementById('configShipModalForm').addEventListener('submit', (event) => {
            event.preventDefault();
            try {
                submit();
            } catch (_) {
                // Validation feedback remains attached to the invalid field.
            }
        });
        document.getElementById('configShipModal').addEventListener('click', (event) => {
            if (event.target === event.currentTarget) close();
        });
        document.querySelectorAll('.config-ship-count').forEach((input) => {
            input.addEventListener('input', () => input.setCustomValidity(''));
        });
    });

    return { open, close };
})();
