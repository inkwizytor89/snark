(() => {
    const profile = {
        id: 'worker',
        'auto-start': 'off09:00-17:00',
        state: 'stopped',
        running: false,
        pid: -1,
        serverStatus: null
    };
    let finishStop;
    let finishRestart;
    let stopRequests = 0;
    let restartCount = 0;
    let alertMessage = '';
    window.alert = (message) => { alertMessage = message; };

    window.fetch = async (url, options = {}) => {
        let payload;
        if (url === '/api/instances/templates') {
            payload = [];
        } else if (url === '/api/instances') {
            payload = [{ ...profile }];
        } else if (url === '/api/instances/worker/status') {
            payload = { ...profile };
        } else if (url === '/api/instances/worker/auto-start') {
            profile['auto-start'] = JSON.parse(options.body)['auto-start'];
            payload = { id: profile.id, 'auto-start': profile['auto-start'] };
        } else if (url === '/api/instances/worker/stop') {
            stopRequests++;
            return new Promise((resolve) => { finishStop = resolve; });
        } else if (url === '/api/instances/worker/restart') {
            restartCount++;
            return new Promise((resolve) => { finishRestart = resolve; });
        } else {
            throw new Error(`Unexpected request: ${url}`);
        }
        return {
            ok: true,
            json: async () => payload,
            text: async () => JSON.stringify(payload)
        };
    };

    const wait = () => new Promise((resolve) => setTimeout(resolve, 30));
    const assert = (condition, message) => {
        if (!condition) throw new Error(message);
    };

    document.addEventListener('DOMContentLoaded', async () => {
        try {
            await wait();
            const card = () => document.querySelector('.instance-item');
            const badge = () => card().querySelector('.auto-badge');
            const button = (mode) => document.querySelector(`[data-time-scheduler] [data-mode="${mode}"]`);
            assert(card().classList.contains('status-stopped'), 'Stopped card must have its state class');
            assert(card().classList.contains('selected'), 'The instance must be selected');
            assert(card().querySelector('.instance-summary .instance-name').textContent === 'worker',
                'The default view must show the instance name');
            assert(!card().querySelector('.instance-summary .status-badge'),
                'The default view must not show a state label');
            assert(!badge(), 'OFF must not show an automatic schedule badge');
            assert(card().querySelector('.instance-hover-controls .btn-start-play')
                    && card().querySelector('.instance-hover-controls .btn-start-properties'),
                'OFF must provide manual starts in the hover controls');
            assert(card().querySelector('.instance-hover-controls .instance-menu-btn'),
                'The menu must be in the hover controls');
            assert(getComputedStyle(card().querySelector('.instance-hover-controls')).display === 'none',
                'Buttons must be hidden until hover');
            assert(getComputedStyle(card().querySelector('.instance-menu-btn')).visibility !== 'visible'
                    || getComputedStyle(card().querySelector('.instance-hover-controls')).display === 'none',
                'The menu must be hidden until hover');
            assert(getComputedStyle(card().querySelector('.instance-summary')).display !== 'none',
                'The name must be visible until hover');
            const hoverRules = [...document.styleSheets].flatMap((sheet) => {
                try {
                    return [...sheet.cssRules].map((rule) => rule.selectorText || '');
                } catch {
                    return [];
                }
            });
            assert(hoverRules.some((rule) => rule.includes('.instance-item:hover .instance-summary')),
                'Hovering must hide the name and schedule');
            assert(hoverRules.some((rule) => rule.includes('.instance-item:hover .instance-hover-controls')),
                'Hovering must reveal the buttons');
            assert(hoverRules.some((rule) => rule.includes('.instance-item:focus-within .instance-hover-controls')),
                'Keyboard focus must also reveal the buttons');
            const controlsRule = [...document.styleSheets].flatMap((sheet) => {
                try {
                    return [...sheet.cssRules];
                } catch {
                    return [];
                }
            }).find((rule) => rule.selectorText === '.instance-hover-controls');
            const menuRule = [...document.styleSheets].flatMap((sheet) => {
                try {
                    return [...sheet.cssRules];
                } catch {
                    return [];
                }
            }).find((rule) => rule.selectorText === '.instance-menu-wrapper');
            assert(controlsRule.style.justifyContent === 'space-between',
                'Manual action buttons and the menu must be aligned on opposite sides');
            assert(menuRule.style.marginLeft === 'auto', 'The menu must align to the right of the card');
            assert(!document.querySelector('.detail-header .status-badge'), 'Overview must not show a state badge');

            button('on').click();
            await wait();
            assert(profile['auto-start'] === 'on09:00-17:00', 'ON must preserve the plan');
            assert(badge().textContent === profile['auto-start'], 'The badge must show the widget value');
            assert(!card().querySelector('.instance-actions'), 'Automatic mode must hide manual controls');
            assert(card().querySelector('.instance-menu-btn'), 'Automatic mode must retain the instance menu on hover');

            for (const [state, expectedClass, color] of [
                ['running', 'status-running', 'rgba(34, 197, 94, 0.3)'],
                ['starting', 'status-starting', 'rgba(59, 130, 246, 0.3)'],
                ['stopping', 'status-stopping', 'rgb(0, 0, 0)'],
                ['disconnected', 'status-disconnected', 'rgba(168, 85, 247, 0.3)'],
                ['logged_out', 'status-logged-out', 'rgba(249, 115, 22, 0.3)'],
                ['stopped', 'status-stopped', 'rgba(0, 0, 0, 0)']
            ]) {
                profile.state = state;
                profile.running = state !== 'stopped';
                document.getElementById('refreshBtn').click();
                await wait();
                assert(card().classList.contains(expectedClass), `${state} must use ${expectedClass}`);
                assert(getComputedStyle(card()).backgroundColor === color, `${state} must use its status color`);
                assert(card().getAttribute('aria-label') === `worker: ${{ running: 'Running', starting: 'Starting',
                    stopping: 'Stopping', disconnected: 'Disconnected', logged_out: 'Logged out', stopped: 'Stopped' }[state]}`,
                    `${state} must remain accessible`);
                assert(!card().querySelector('.instance-actions'), `${state} must not expose automatic controls`);
                assert(card().querySelectorAll('.instance-summary .status-badge').length === 1
                        && badge().textContent === profile['auto-start'],
                    `${state} must show the schedule badge but no state label`);
            }

            button('').click();
            const dialog = document.querySelector('[data-time-scheduler] dialog');
            dialog.querySelector('input').value = '10:00-11:00;12:00-13:00';
            dialog.querySelector('form').requestSubmit();
            await wait();
            assert(badge().textContent === profile['auto-start'], 'Plan mode must show the complete schedule');
            button('off').click();
            await wait();
            assert(!badge() && card().querySelector('.instance-hover-controls .btn-start-play'),
                'OFF must restore manual start in hover controls');
            profile.state = 'running';
            profile.running = true;
            document.getElementById('refreshBtn').click();
            await wait();
            assert(card().querySelector('.instance-hover-controls .btn-stop')
                    && card().querySelector('.instance-hover-controls .btn-restart'),
                'OFF must restore manual stop and restart in hover controls');

            const restart = window.restartInstance('worker');
            assert(card().classList.contains('status-stopping'), 'Restart must immediately show Stopping');
            window.restartInstance('worker');
            assert(restartCount === 1, 'A second restart request must be ignored');
            document.getElementById('refreshBtn').click();
            await wait();
            assert(card().classList.contains('status-stopping'), 'Stale running status must not hide Stopping');
            profile.state = 'starting';
            document.getElementById('refreshBtn').click();
            await wait();
            assert(card().classList.contains('status-starting'), 'The restart must show Starting after Stopping');
            assert(!card().querySelector('.instance-actions'), 'Manual controls must remain hidden during restart');
            finishRestart({ ok: true, json: async () => ({ message: 'Instance restarted' }) });
            await restart;
            assert(card().classList.contains('status-starting'), 'Starting must remain until a new status arrives');
            profile.state = 'running';
            await new Promise((resolve) => setTimeout(resolve, 1200));
            assert(card().classList.contains('status-running'), 'Running must follow the new worker status');

            const failedRestart = window.restartInstance('worker');
            finishRestart({ ok: false, status: 500, json: async () => ({ message: 'Restart failed' }) });
            await failedRestart;
            assert(alertMessage.includes('Restart failed'), 'Restart failures must be visible');
            assert(card().classList.contains('status-running'), 'A failed restart must restore the observed state');

            const stop = window.stopInstance('worker');
            assert(card().classList.contains('status-stopping'), 'Clicking stop must immediately show Stopping');
            assert(card().getAttribute('aria-label') === 'worker: Stopping', 'Stopping must remain accessible');
            assert(!card().querySelector('.instance-summary .status-badge'), 'Stopping must not display a state label');
            assert(!card().querySelector('.instance-actions'), 'Stopping must hide conflicting manual actions');
            window.stopInstance('worker');
            assert(stopRequests === 1, 'A second stop request must be ignored');
            document.getElementById('refreshBtn').click();
            await wait();
            assert(card().classList.contains('status-stopping'), 'Refresh must not overwrite a pending stop');
            profile.state = 'stopped';
            profile.running = false;
            finishStop({ ok: true, json: async () => ({ message: 'Instance stopped' }) });
            await stop;
            assert(card().classList.contains('status-stopped'), 'Stopped must follow confirmed termination');
            assert(card().querySelector('.btn-start-play'), 'Manual start must return after termination');

            profile.state = 'running';
            profile.running = true;
            document.getElementById('refreshBtn').click();
            await wait();
            const failedStop = window.stopInstance('worker');
            finishStop({ ok: false, status: 500, json: async () => ({ message: 'Shutdown failed' }) });
            await failedStop;
            assert(alertMessage.includes('Shutdown failed'), 'Stop failures must be visible');
            assert(card().classList.contains('status-running'), 'A failed stop must not report Stopped');

            document.body.dataset.testResult = 'pass';
            if (window.parent !== window) window.parent.document.body.dataset.testResult = 'pass';
        } catch (error) {
            document.body.dataset.testResult = 'fail';
            if (window.parent !== window) {
                window.parent.document.body.dataset.testResult = 'fail';
                window.parent.document.body.append(error.stack);
            }
            console.error(error);
        }
    });
})();
