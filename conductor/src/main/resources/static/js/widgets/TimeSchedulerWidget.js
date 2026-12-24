window.TimeSchedulerWidget = class TimeSchedulerWidget {
    #mode;
    #timePlan;

    constructor(value = undefined) {
        let mode;
        let timePlan;
        if (value === undefined) {
            mode = 'off';
            timePlan = '';
        } else if (typeof value === 'string') {
            mode = value.startsWith('on') ? 'on' : value.startsWith('off') ? 'off' : '';
            timePlan = value.slice(mode.length);
        } else if (value !== null && typeof value === 'object') {
            ({ mode = '', timePlan = '' } = value);
        }
        if (!['', 'on', 'off'].includes(mode) || typeof timePlan !== 'string') {
            throw new TypeError('Invalid TimeSchedulerWidget mode or time plan');
        }

        this.#mode = mode;
        this.#timePlan = timePlan;
        this.element = document.createElement('div');
        this.element.className = 'time-scheduler-widget';
        this.element.innerHTML = `
            <div class="time-scheduler-buttons" role="group" aria-label="Time scheduler">
                <button type="button" class="btn-secondary" data-mode="on">ON</button>
                <button type="button" class="btn-secondary time-scheduler-plan" data-mode=""></button>
                <button type="button" class="btn-secondary" data-mode="off">OFF</button>
            </div>
            <dialog class="modal-card time-scheduler-dialog" aria-label="Edit time plan">
                <h3>Edit time plan</h3>
                <form>
                    <label class="placeholder-field">
                        <span>Time plan</span>
                        <input type="text" autocomplete="off">
                    </label>
                    <p class="modal-subtitle time-scheduler-example">Example: 09:20?8M-09:39;10:20?8M-10:39;14:20?8M-14:39</p>
                    <div class="modal-actions">
                        <button type="button" class="btn-secondary" data-action="cancel">Cancel</button>
                        <button type="submit" class="btn-primary">Confirm</button>
                    </div>
                </form>
            </dialog>`;

        this.buttons = this.element.querySelectorAll('[data-mode]');
        this.planButton = this.element.querySelector('.time-scheduler-plan');
        this.dialog = this.element.querySelector('dialog');
        this.input = this.dialog.querySelector('input');

        this.buttons.forEach((button) => {
            button.addEventListener('click', () => {
                if (button.dataset.mode === '') {
                    this.input.value = this.#timePlan;
                    this.dialog.showModal();
                    this.input.focus();
                } else {
                    this.#update(button.dataset.mode, this.#timePlan);
                }
            });
        });
        this.dialog.querySelector('[data-action="cancel"]').addEventListener('click', () => this.dialog.close());
        this.dialog.querySelector('form').addEventListener('submit', (event) => {
            event.preventDefault();
            const timePlan = this.input.value;
            this.dialog.close();
            this.#update('', timePlan);
        });
        this.#render();
    }

    getValue() {
        return this.#mode + this.#timePlan;
    }

    #update(mode, timePlan) {
        const changed = mode !== this.#mode || timePlan !== this.#timePlan;
        this.#mode = mode;
        this.#timePlan = timePlan;
        this.#render();
        if (changed) {
            this.element.dispatchEvent(new Event('change', { bubbles: true }));
        }
    }

    #render() {
        this.planButton.textContent = this.#timePlan || 'TimePlan';
        this.buttons.forEach((button) => {
            const active = button.dataset.mode === this.#mode;
            button.classList.toggle('is-active', active);
            button.setAttribute('aria-pressed', String(active));
        });
    }
};
