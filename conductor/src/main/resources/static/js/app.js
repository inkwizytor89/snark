function initApp() {
    const term = {
        write: () => {},
        clear: () => {},
    };

    let ws;
    let instances = [];
    let startTemplates = [];
    let selectedInstance = null;
    let activeMenuInstanceId = null;
    let pendingInstanceCreation = null;
    let pendingDiscordChannelInstanceId = null;
    let activeDetailsTab = 'overview';
    const schedulerStates = new Map();
    const schedulerErrors = new Map();
    const schedulerVersions = new Map();
    const stoppingRequests = new Set();
    const restartRequests = new Map();
    const stopVersions = new Map();
    const propertiesImportStates = new Map();
    const coordinatesState = new Map();
    const commandsState = new Map();
    const expressionsState = new Map();
    const cacheEntriesStates = new Map();
    const managedThreadsStates = new Map();

    const createSection = document.getElementById('createInstanceForm');
    const createToggleBtn = document.getElementById('createToggleBtn');
    const instancesList = document.getElementById('instancesList');
    const instanceDetails = document.getElementById('instanceDetails');
    const workspace = document.querySelector('.workspace');
    const startTemplateSelect = document.getElementById('startTemplateSelect');
    const placeholderModal = document.getElementById('placeholderModal');
    const placeholderForm = document.getElementById('placeholderForm');
    const placeholderFields = document.getElementById('placeholderFields');
    const placeholderModalSubtitle = document.getElementById('placeholderModalSubtitle');
    const discordChannelModal = document.getElementById('discordChannelModal');
    const discordChannelForm = document.getElementById('discordChannelForm');
    const discordChannelModalSubtitle = document.getElementById('discordChannelModalSubtitle');
    const discordChannelIdInput = document.getElementById('discordChannelIdInput');
    const discordChannelModalFeedback = document.getElementById('discordChannelModalFeedback');
    const saveDiscordChannelBtn = document.getElementById('saveDiscordChannelBtn');

    const configThreadModal = document.getElementById('configThreadModal');
    const configThreadForm = document.getElementById('configThreadForm');
    const configThreadExistingModule = document.getElementById('configThreadExistingModule');
    const configThreadNewModule = document.getElementById('configThreadNewModule');
    const configThreadSelect = document.getElementById('configThreadSelect');
    const configThreadName = document.getElementById('configThreadName');
    const configThreadDefinitionFields = document.getElementById('configThreadDefinitionFields');
    const configThreadModalSubtitle = document.getElementById('configThreadModalSubtitle');
    const configThreadModalMessage = document.getElementById('configThreadModalMessage');
    const saveConfigThreadBtn = document.getElementById('saveConfigThreadBtn');
    const addConfigModal = document.getElementById('addConfigModal');
    const addConfigForm = document.getElementById('addConfigForm');
    const addConfigKey = document.getElementById('addConfigKey');
    const addConfigValue = document.getElementById('addConfigValue');
    const addConfigModalFeedback = document.getElementById('addConfigModalFeedback');
    const confirmAddConfigBtn = document.getElementById('confirmAddConfigBtn');
    let addConfigContext = null;
    const globalSettingsModal = document.getElementById('globalSettingsModal');
    const globalSettingsForm = document.getElementById('globalSettingsForm');
    const globalSettingsFeedback = document.getElementById('globalSettingsFeedback');

    const configState = createEmptyConfigState();
    const expandedConfigModules = new Set();
    const expandedConfigThreads = new Set();

    if (window.ConfigModalRegistry && window.StringModal) {
        window.ConfigModalRegistry.register('String', window.StringModal);
        window.ConfigModalRegistry.register('java.lang.String', window.StringModal);
    }
    if (window.ConfigModalRegistry && window.ScheduleModal) {
        window.ConfigModalRegistry.register('Schedule', window.ScheduleModal);
        window.ConfigModalRegistry.register('org.enoch.common.time.Schedule', window.ScheduleModal);
        window.ConfigModalRegistry.register('TimeScheduler', window.ScheduleModal);
        window.ConfigModalRegistry.register('org.enoch.common.time.TimeScheduler', window.ScheduleModal);
    }
    if (window.ConfigModalRegistry && window.DurationModal) {
        window.ConfigModalRegistry.register('Duration', window.DurationModal);
        window.ConfigModalRegistry.register('org.enoch.common.time.Duration', window.DurationModal);
    }
    if (window.ConfigModalRegistry && window.CoordinateModal) {
        window.ConfigModalRegistry.register('Coordinate', window.CoordinateModal);
        window.ConfigModalRegistry.register('org.enoch.common.type.Coordinate', window.CoordinateModal);
    }
    if (window.ConfigModalRegistry && window.ShipModal) {
        window.ConfigModalRegistry.register('ShipsMap', window.ShipModal);
        window.ConfigModalRegistry.register('ShipMap', window.ShipModal);
        window.ConfigModalRegistry.register('org.enoch.snark.instance.model.to.ShipsMap', window.ShipModal);
        window.ConfigModalRegistry.register('org.enoch.common.type.ShipsMap', window.ShipModal);
        window.ConfigModalRegistry.register('org.enoch.common.type.ShipMap', window.ShipModal);
    }

    function createEmptyConfigState() {
        return {
            instanceId: null,
            status: 'idle',
            configs: [],
            modules: [],
            error: '',
            bannerMessage: '',
            bannerType: '',
            dirtyValues: {},
            rowErrors: {},
            pendingActions: {},
            pendingMutation: '',
            definitions: [],
            availableTypes: [],
            definitionsStatus: 'idle',
            definitionsError: '',
            modalThread: '',
            modalThreadName: '',
            modalExistingModule: 'global',
            modalNewModule: '',
            modalValues: {},
            threadDefinitions: [],
            modalError: '',
            modalSaving: false
        };
    }

    function resetConfigState(instanceId) {
        const next = createEmptyConfigState();
        next.instanceId = instanceId;
        Object.assign(configState, next);
    }

    function escapeHtml(value) {
        return String(value ?? '')
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function sortInstances(list) {
        return [...list].sort((a, b) => {
            const runningDiff = Number(!!b.running) - Number(!!a.running);
            if (runningDiff !== 0) {
                return runningDiff;
            }

            return String(a.id).localeCompare(String(b.id));
        });
    }

    function getSelectedInstance() {
        const inst = instances.find((candidate) => candidate.id === selectedInstance);
        return inst ? displayInstance(inst) : null;
    }

    function displayInstance(inst) {
        const restart = restartRequests.get(inst.id);
        return stoppingRequests.has(inst.id) || (restart && !restart.starting)
            ? { ...inst, state: 'stopping' }
            : inst;
    }

    function observeRestartState(id, state) {
        const restart = restartRequests.get(id);
        if (restart && state === 'starting') {
            restart.starting = true;
        }
    }

    function preserveLifecycle(current, update) {
        return {
            ...update,
            running: current.running,
            state: current.state,
            pid: current.pid,
            statusMessage: current.statusMessage,
            serverStatus: current.serverStatus
        };
    }

    function formatNavigatorStatusText(navigatorStatus) {
        if (!navigatorStatus) {
            return '';
        }
        const fleetCount = navigatorStatus.fleetCount ?? 0;
        const fleetMax = navigatorStatus.fleetMax ?? 0;
        const expeditionCount = navigatorStatus.expeditionCount ?? 0;
        const expeditionMax = navigatorStatus.expeditionMax ?? 0;
        const baseText = `${fleetCount} / ${fleetMax} ${expeditionCount} / ${expeditionMax}`;
        const missions = navigatorStatus.missions && typeof navigatorStatus.missions === 'object'
            ? Object.entries(navigatorStatus.missions)
                .filter(([_, count]) => Number(count) > 0)
                .sort(([left], [right]) => left.localeCompare(right))
                .map(([mission, count]) => `${String(mission).charAt(0)}:${count}`)
            : [];
        return missions.length ? `${baseText} ${missions.join(' ')}` : baseText;
    }

    function getInstanceStatusText(inst) {
        if (inst.state === 'starting') {
            return 'Instance is starting and waiting for its first status update.';
        }
        if (inst.state === 'stopping') {
            return 'Instance is stopping and waiting for its process to exit.';
        }
        if (inst.state === 'logged_out') {
            return inst.statusMessage || 'Waiting for the next retry.';
        }
        if (inst.state === 'disconnected') {
            return 'Worker disconnected; conductor is waiting for recovery.';
        }
        if (inst.state === 'stopped') {
            return 'Instance is stopped. Start it to receive status updates.';
        }

        const navigatorStatus = inst.serverStatus && inst.serverStatus.navigatorStatus;
        if (navigatorStatus) {
            const formatted = formatNavigatorStatusText(navigatorStatus);
            if (formatted) {
                return formatted;
            }
        }

        if (inst.statusMessage && String(inst.statusMessage).trim()) {
            return inst.statusMessage;
        }

        return 'Awaiting the next status update...';
    }

    function getInstanceStateLabel(inst) {
        switch (inst.state) {
            case 'starting':
                return 'Starting';
            case 'stopping':
                return 'Stopping';
            case 'logged_out':
                return 'Logged out';
            case 'disconnected':
                return 'Disconnected';
            case 'running':
                return 'Running';
            default:
                return 'Stopped';
        }
    }

    function getInstanceStateClass(inst) {
        switch (inst.state) {
            case 'starting':
                return 'status-starting';
            case 'stopping':
                return 'status-stopping';
            case 'logged_out':
                return 'status-logged-out';
            case 'disconnected':
                return 'status-disconnected';
            case 'running':
                return 'status-running';
            default:
                return 'status-stopped';
        }
    }

    function syncConfigStateSelection() {
        if (configState.instanceId !== selectedInstance) {
            resetConfigState(selectedInstance);
            closeConfigThreadModal();
        }
    }

    async function loadInstances() {
        try {
            const versions = new Map(schedulerVersions);
            const lifecycleVersions = new Map(stopVersions);
            const response = await fetch('/api/instances');
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const previousSelection = selectedInstance;
            const loaded = await response.json();
            instances = sortInstances(loaded.map((item) => {
                const state = schedulerStates.get(item.id);
                const previous = instances.find((candidate) => candidate.id === item.id);
                const changed = schedulerVersions.get(item.id) !== versions.get(item.id);
                let profile = { ...item, autoStart: item['auto-start'] };
                if (previous && lifecycleVersions.get(item.id) !== stopVersions.get(item.id)) {
                    profile = preserveLifecycle(previous, profile);
                }
                return previous && ((state && state.saving) || changed)
                    ? { ...profile, autoStart: previous.autoStart }
                    : profile;
            }));

            if (!selectedInstance || !instances.some((inst) => inst.id === selectedInstance)) {
                const preferredInstance = instances.find((inst) => inst.running) || instances[0] || null;
                selectedInstance = preferredInstance ? preferredInstance.id : null;
            }

            if (previousSelection !== selectedInstance) {
                syncConfigStateSelection();
                if (activeDetailsTab === 'expressions' && selectedInstance) {
                    loadExpressionCache(selectedInstance);
                }
                if (activeDetailsTab === 'cache-entries' && selectedInstance) {
                    loadCacheEntries(selectedInstance);
                }
            }

            renderInstances();
            renderInstanceDetails();
            await refreshInstanceStatuses();
        } catch (error) {
            term.write('✗ Failed to load instances: ' + error.message + '\r\n');
            instancesList.innerHTML = '<div class="loading">Error loading instances</div>';
        }
    }

    async function refreshInstanceStatuses() {
        if (!instances.length) {
            renderInstanceDetails();
            return;
        }

        const updates = await Promise.all(instances.map(async (inst) => {
            try {
                const version = schedulerVersions.get(inst.id);
                const stopVersion = stopVersions.get(inst.id);
                const response = await fetch(`/api/instances/${encodeURIComponent(inst.id)}/status`);

                if (!response.ok) {
                    throw new Error(`HTTP ${response.status}: ${response.statusText}`);
                }

                const status = await response.json();
                return {
                    id: inst.id,
                    running: status.running,
                    state: status.state,
                    pid: status.pid,
                    statusMessage: status.statusMessage,
                    serverStatus: status.serverStatus,
                    properties: status.properties,
                    autoStart: status['auto-start'],
                    schedulerVersion: version,
                    stopVersion
                };
            } catch (error) {
                return {
                    id: inst.id,
                    statusMessage: 'Status unavailable right now.'
                };
            }
        }));

        const updatesById = new Map(updates.map((update) => [update.id, update]));
        instances = sortInstances(instances.map((inst) => {
            const update = updatesById.get(inst.id);
            if (!update) return inst;
            const { schedulerVersion, stopVersion, ...status } = update;
            const state = schedulerStates.get(inst.id);
            if ((state && state.saving) || schedulerVersions.get(inst.id) !== schedulerVersion) {
                delete status.autoStart;
            }
            if (stopVersions.get(inst.id) !== stopVersion) {
                return { ...inst, ...preserveLifecycle(inst, status) };
            }
            observeRestartState(inst.id, status.state);
            return { ...inst, ...status };
        }));
        renderInstances();
        renderInstanceDetails();
    }

    async function loadStartTemplates() {
        try {
            const response = await fetch('/api/instances/templates');

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            startTemplates = await response.json();

            if (!startTemplates.length) {
                startTemplateSelect.innerHTML = '<option value="">No templates available</option>';
                startTemplateSelect.disabled = true;
                return;
            }

            startTemplateSelect.disabled = false;
            startTemplateSelect.innerHTML = '';
            startTemplates.forEach((template, index) => {
                const option = document.createElement('option');
                option.value = template.name;
                option.textContent = template.name;
                if (index === 0) {
                    option.selected = true;
                }
                startTemplateSelect.appendChild(option);
            });
        } catch (error) {
            term.write('✗ Failed to load templates: ' + error.message + '\r\n');
            startTemplateSelect.innerHTML = '<option value="">No templates available</option>';
            startTemplateSelect.disabled = true;
        }
    }

    function renderInstances() {
        if (instances.length === 0) {
            instancesList.innerHTML = '<div class="loading">No instances</div>';
            return;
        }

        if (activeMenuInstanceId && !instances.some((inst) => inst.id === activeMenuInstanceId)) {
            activeMenuInstanceId = null;
        }

        instancesList.innerHTML = instances.map(displayInstance).map((inst) => `
            <div class="instance-item ${getInstanceStateClass(inst)} ${selectedInstance === inst.id ? 'selected' : ''} ${activeMenuInstanceId === inst.id ? 'menu-open' : ''}" data-id="${escapeHtml(inst.id)}" role="group" aria-label="${escapeHtml(inst.id)}: ${getInstanceStateLabel(inst)}">
                <div class="instance-top">
                    <div class="instance-summary">
                            <div class="instance-name">${escapeHtml(inst.id)}</div>
                            ${inst.autoStart && !inst.autoStart.startsWith('off') ? `<span class="status-badge auto-badge">${escapeHtml(inst.autoStart)}</span>` : ''}
                    </div>
                    <div class="instance-hover-controls ${!inst.autoStart || inst.autoStart.startsWith('off') ? 'has-manual-actions' : ''}">
                        ${inst.state !== 'stopping' && !(inst.state === 'starting' && !inst.running) && !restartRequests.has(inst.id) && (!inst.autoStart || inst.autoStart.startsWith('off')) ? `<div class="instance-actions">
                    ${inst.running
                        ? `<button type="button" class="btn-action btn-stop" aria-label="Stop instance" title="Stop" onclick="stopInstance('${escapeHtml(inst.id)}')"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="6" y="6" width="12" height="12" rx="1" /></svg></button>
                           <button type="button" class="btn-action btn-restart" aria-label="Restart instance" title="Restart" onclick="restartInstance('${escapeHtml(inst.id)}')"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 11a8 8 0 1 0-2.34 5.66M20 4v7h-7" /></svg></button>`
                        : `<button type="button" class="btn-action btn-start-play" aria-label="Start instance without properties" title="Start without properties" onclick="startInstanceWithoutProperties('${escapeHtml(inst.id)}')"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 5v14l11-7z" /></svg></button>
                           <button type="button" class="btn-action btn-start-properties" aria-label="Start instance with properties" title="Start with properties" onclick="startInstance('${escapeHtml(inst.id)}')"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 2h9l5 5v15H6zM14 2v6h6M9 13h8M9 17h8" /></svg></button>`
                    }
                        </div>` : ''}
                        <div class="instance-menu-wrapper">
                            <button
                                type="button"
                                class="instance-menu-btn"
                                data-menu-button="true"
                                data-id="${escapeHtml(inst.id)}"
                                aria-haspopup="true"
                                aria-expanded="${activeMenuInstanceId === inst.id ? 'true' : 'false'}"
                                title="Instance actions"
                            >⋮</button>
                            <div class="instance-menu ${activeMenuInstanceId === inst.id ? 'open' : ''}" data-menu-for="${escapeHtml(inst.id)}">
                                ${inst.discordChannelId ? `
                                    <button type="button" class="instance-menu-action" data-action="clear-discord-channel" data-id="${escapeHtml(inst.id)}">
                                        Clear Discord channel
                                    </button>
                                ` : `
                                    <button type="button" class="instance-menu-action" data-action="set-discord-channel" data-id="${escapeHtml(inst.id)}">
                                        Set Discord channel
                                    </button>
                                `}
                                <button type="button" class="instance-menu-action danger" data-action="delete" data-id="${escapeHtml(inst.id)}">
                                    Delete instance
                                </button>
                            </div>
                        </div>
                    </div>
                </div>
            </div>
        `).join('');
    }

    function renderInstanceDetails() {
        const inst = getSelectedInstance();
        const schedulerState = inst && schedulerStates.get(inst.id);
        const focusedExpressionField = instanceDetails.contains(document.activeElement)
            ? document.activeElement.dataset.expressionField : null;
        const focusedCacheField = instanceDetails.contains(document.activeElement)
            ? document.activeElement.dataset.cacheEntryField : null;
        const focusedField = focusedExpressionField || focusedCacheField;
        const selectionStart = focusedField ? document.activeElement.selectionStart : null;
        const selectionEnd = focusedField ? document.activeElement.selectionEnd : null;

        if (inst && activeDetailsTab === 'overview' && schedulerState
                && schedulerState.widget.dialog.open) {
            return;
        }
        if (!inst) {
            instanceDetails.innerHTML = '<div class="loading">Select an instance to see details</div>';
            return;
        }

        instanceDetails.innerHTML = `
            <div class="detail-card">
                <div class="detail-header">
                    <div class="detail-title">${escapeHtml(inst.id)}</div>
                </div>
                <div class="detail-tabs">
                    <button type="button" class="detail-tab ${activeDetailsTab === 'overview' ? 'is-active' : ''}" data-detail-tab="overview">Overview</button>
                    <button type="button" class="detail-tab ${activeDetailsTab === 'coordinates' ? 'is-active' : ''}" data-detail-tab="coordinates">Coordinates</button>
                    <button type="button" class="detail-tab ${activeDetailsTab === 'configs' ? 'is-active' : ''}" data-detail-tab="configs">Configs</button>
                    <button type="button" class="detail-tab ${activeDetailsTab === 'commands' ? 'is-active' : ''}" data-detail-tab="commands">Commands</button>
                    <button type="button" class="detail-tab ${activeDetailsTab === 'expressions' ? 'is-active' : ''}" data-detail-tab="expressions">Expressions</button>
                    <button type="button" class="detail-tab ${activeDetailsTab === 'cache-entries' ? 'is-active' : ''}" data-detail-tab="cache-entries">CacheEntries</button>
                </div>
                <div class="detail-tab-panel">
                    ${activeDetailsTab === 'configs'
                        ? renderConfigsTab(inst)
                        : activeDetailsTab === 'coordinates'
                            ? renderCoordinatesTab(inst)
                            : activeDetailsTab === 'commands'
                                ? renderCommandsTab(inst)
                                : activeDetailsTab === 'expressions'
                                    ? renderExpressionsTab(inst)
                                    : activeDetailsTab === 'cache-entries'
                                        ? renderCacheEntriesTab(inst)
                                        : renderOverviewTab(inst)}
                </div>
            </div>
        `;
        if (activeDetailsTab === 'overview') {
            renderTimeScheduler(inst);
        }
        if ((focusedExpressionField && activeDetailsTab === 'expressions')
                || (focusedCacheField && activeDetailsTab === 'cache-entries')) {
            const selector = focusedExpressionField
                ? `[data-expression-field="${focusedExpressionField}"]`
                : `[data-cache-entry-field="${focusedCacheField}"]`;
            const field = instanceDetails.querySelector(selector);
            if (field) {
                field.focus();
                field.setSelectionRange(selectionStart, selectionEnd);
            }
        }
    }

    function getCacheEntriesState(instanceId) {
        if (!cacheEntriesStates.has(instanceId)) {
            cacheEntriesStates.set(instanceId, {
                key: '', value: '', entries: [], status: 'idle', loadError: '', putError: '',
                result: '', saving: false, version: 0
            });
        }
        return cacheEntriesStates.get(instanceId);
    }

    function renderCacheEntriesTab(inst) {
        const state = getCacheEntriesState(inst.id);
        const emptyMessage = state.status === 'error' ? 'Cache entries unavailable'
            : state.status === 'loading' ? 'Loading cache entries...'
                : state.status === 'idle' ? 'Cache entries not loaded' : 'No cache entries';
        const rows = state.entries.map((entry) => `
            <tr>
                <td>${escapeHtml(entry.id)}</td>
                <td>${escapeHtml(entry.key)}</td>
                <td>${entry.value === null ? '<em>null</em>' : escapeHtml(entry.value)}</td>
                <td>${escapeHtml(entry.created)}</td>
                <td>${escapeHtml(entry.updated)}</td>
            </tr>
        `).join('');
        return `
            <div class="expression-form">
                <label>Key<input type="text" data-cache-entry-field="key" value="${escapeHtml(state.key)}"></label>
                <label>Value<input type="text" data-cache-entry-field="value" value="${escapeHtml(state.value)}"></label>
                <button type="button" class="btn-primary" data-cache-entry-action="put" ${state.saving ? 'disabled' : ''}>
                    ${state.saving ? 'Saving...' : 'Put'}
                </button>
            </div>
            ${state.putError ? `<div class="config-feedback is-error">${escapeHtml(state.putError)}</div>` : ''}
            ${state.result ? `<div class="config-feedback is-success">${escapeHtml(state.result)}</div>` : ''}
            ${state.loadError ? `<div class="config-feedback is-error">${escapeHtml(state.loadError)}</div>` : ''}
            <div class="expression-table-wrapper">
                <table class="expression-table" data-cache-entries-table>
                    <thead><tr><th>ID</th><th>Key</th><th>Value</th><th>Created</th><th>Updated</th></tr></thead>
                    <tbody>${rows || `<tr><td colspan="5">${emptyMessage}</td></tr>`}</tbody>
                </table>
            </div>
        `;
    }

    async function loadCacheEntries(instanceId) {
        const state = getCacheEntriesState(instanceId);
        const version = ++state.version;
        state.status = 'loading';
        state.loadError = '';
        if (selectedInstance === instanceId && activeDetailsTab === 'cache-entries') renderInstanceDetails();
        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(instanceId)}/expressions/cache-entries`);
            if (state.version !== version) return;
            if (!Array.isArray(payload?.entries)) throw new Error('Invalid cache entries response');
            state.entries = payload.entries;
            state.status = 'loaded';
        } catch (error) {
            if (state.version !== version) return;
            state.entries = [];
            state.status = 'error';
            state.loadError = `Failed to load cache entries: ${error.message}`;
        }
        if (selectedInstance === instanceId && activeDetailsTab === 'cache-entries') renderInstanceDetails();
    }

    async function putCacheEntry(instanceId) {
        const state = getCacheEntriesState(instanceId);
        if (state.saving) return;
        state.result = '';
        state.putError = '';
        if (!state.key.trim()) {
            state.putError = 'Key is required';
            renderInstanceDetails();
            return;
        }
        state.saving = true;
        renderInstanceDetails();
        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(instanceId)}/expressions/cache-entries`, {
                method: 'PUT',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ key: state.key, value: state.value })
            });
            if (payload?.success !== true) throw new Error('Instance did not confirm the save');
            state.result = 'Cache entry saved';
            await loadCacheEntries(instanceId);
        } catch (error) {
            state.putError = `Failed to save cache entry: ${error.message}`;
        } finally {
            state.saving = false;
            if (selectedInstance === instanceId && activeDetailsTab === 'cache-entries') renderInstanceDetails();
        }
    }

    function getExpressionsState(instanceId) {
        if (!expressionsState.has(instanceId)) {
            expressionsState.set(instanceId, {
                expression: '', context: '{"key1":"value1","key2":"value2"}', returnType: 'String',
                entries: [], status: 'idle', cacheError: '', evaluationError: '', result: null,
                evaluating: false, cacheVersion: 0
            });
        }
        return expressionsState.get(instanceId);
    }

    function renderExpressionsTab(inst) {
        const state = getExpressionsState(inst.id);
        const emptyMessage = state.status === 'error' ? 'Cache unavailable'
            : state.status === 'loading' ? 'Loading cache...'
                : state.status === 'idle' ? 'Cache not loaded' : 'No cached expressions';
        const rows = state.entries.map((entry) => `
            <tr>
                <td>${escapeHtml(entry.keys.join(', '))}</td>
                <td>${escapeHtml(entry.value)}</td>
                <td>${escapeHtml(entry.expiresAt)}</td>
            </tr>
        `).join('');
        return `
            <div class="expression-form">
                <label>Expression<input type="text" data-expression-field="expression" value="${escapeHtml(state.expression)}"></label>
                <label>Context (JSON)<input type="text" data-expression-field="context" value="${escapeHtml(state.context)}"></label>
                <label>Return type<input type="text" data-expression-field="returnType" value="${escapeHtml(state.returnType)}"></label>
                <button type="button" class="btn-primary" data-expression-action="evaluate" ${state.evaluating ? 'disabled' : ''}>
                    ${state.evaluating ? 'Evaluating...' : 'Evaluate'}
                </button>
            </div>
            ${state.evaluationError ? `<div class="config-feedback is-error">${escapeHtml(state.evaluationError)}</div>` : ''}
            ${state.result !== null ? `<div class="expression-result">Result: ${escapeHtml(state.result)}</div>` : ''}
            ${state.cacheError ? `<div class="config-feedback is-error">${escapeHtml(state.cacheError)}</div>` : ''}
            ${state.status === 'loading' ? '<div class="loading">Loading cache...</div>' : ''}
            <div class="expression-table-wrapper">
                <table class="expression-table">
                    <thead><tr><th>Keys</th><th>Value</th><th>Expires at</th></tr></thead>
                    <tbody>${rows || `<tr><td colspan="3">${emptyMessage}</td></tr>`}</tbody>
                </table>
            </div>
        `;
    }

    async function loadExpressionCache(instanceId) {
        const state = getExpressionsState(instanceId);
        const version = ++state.cacheVersion;
        state.status = 'loading';
        state.cacheError = '';
        if (selectedInstance === instanceId && activeDetailsTab === 'expressions') renderInstanceDetails();
        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(instanceId)}/expressions/cache`);
            if (state.cacheVersion !== version) return;
            state.entries = payload.entries;
            state.status = 'loaded';
        } catch (error) {
            if (state.cacheVersion !== version) return;
            state.entries = [];
            state.status = 'error';
            state.cacheError = `Failed to load cache: ${error.message}`;
        }
        if (selectedInstance === instanceId && activeDetailsTab === 'expressions') renderInstanceDetails();
    }

    async function evaluateExpression(instanceId) {
        const state = getExpressionsState(instanceId);
        if (state.evaluating) return;
        let context;
        try {
            context = JSON.parse(state.context);
            if (!context || Array.isArray(context) || typeof context !== 'object') {
                throw new Error('Context must be a JSON object');
            }
        } catch (error) {
            state.evaluationError = `Invalid context: ${error.message}`;
            state.result = null;
            renderInstanceDetails();
            return;
        }
        state.evaluating = true;
        state.evaluationError = '';
        state.result = null;
        renderInstanceDetails();
        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(instanceId)}/expressions/evaluate`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ expression: state.expression, context, returnType: state.returnType })
            });
            state.result = payload.result;
            await loadExpressionCache(instanceId);
        } catch (error) {
            state.evaluationError = `Evaluation failed: ${error.message}`;
        } finally {
            state.evaluating = false;
            if (selectedInstance === instanceId && activeDetailsTab === 'expressions') renderInstanceDetails();
        }
    }

    function renderTimeScheduler(inst) {
        const autoStart = inst.autoStart || 'off';
        let schedulerState = schedulerStates.get(inst.id);
        if (!schedulerState || (!schedulerState.saving && schedulerState.savedValue !== autoStart)) {
            const widget = new window.TimeSchedulerWidget(autoStart);
            const state = { id: inst.id, widget, savedValue: autoStart, saving: false };
            schedulerState = state;
            schedulerStates.set(inst.id, state);
            widget.element.addEventListener('change', async () => {
                state.saving = true;
                schedulerErrors.delete(state.id);
                widget.buttons.forEach((button) => { button.disabled = true; });
                try {
                    const result = await apiRequestJson(`/api/instances/${encodeURIComponent(state.id)}/auto-start`, {
                        method: 'PUT',
                        headers: { 'Content-Type': 'application/json' },
                        body: JSON.stringify({ 'auto-start': widget.getValue() })
                    });
                    state.savedValue = result['auto-start'];
                    schedulerVersions.set(state.id, (schedulerVersions.get(state.id) || 0) + 1);
                    instances = instances.map((item) => item.id === state.id
                        ? { ...item, autoStart: result['auto-start'] }
                        : item);
                } catch (error) {
                    schedulerErrors.set(state.id, `Failed to save schedule: ${error.message}`);
                    if (schedulerStates.get(state.id) === state) schedulerStates.delete(state.id);
                } finally {
                    state.saving = false;
                    widget.buttons.forEach((button) => { button.disabled = false; });
                    renderInstances();
                    if (selectedInstance === state.id && activeDetailsTab === 'overview') {
                        renderInstanceDetails();
                    }
                }
            });
        }
        instanceDetails.querySelector('[data-time-scheduler]').appendChild(schedulerState.widget.element);
        const feedback = instanceDetails.querySelector('[data-scheduler-error]');
        feedback.textContent = schedulerErrors.get(inst.id) || '';
        feedback.hidden = !feedback.textContent;
    }

    function renderCoordinatesTab(inst) {
        const state = coordinatesState.get(inst.id) || { status: 'idle', colonies: [] };
        const feedback = state.status === 'loading'
            ? '<div class="loading">Loading planets and moons...</div>'
            : state.status === 'error'
                ? `<div class="config-feedback is-error">${escapeHtml(state.error)}</div>`
                : state.status === 'loaded' && state.colonies.length === 0
                    ? '<div class="loading">No planets or moons found</div>'
                    : state.status === 'idle'
                        ? '<div class="loading">Load coordinate data from the instance to view its planets and moons.</div>'
                        : '';
        const coordinates = state.details;
        const colonies = state.colonies || [];
        const colonyItems = colonies.length
            ? colonies.map((colony) => {
                const ships = colony.ships && Object.keys(colony.ships).length
                    ? Object.entries(colony.ships)
                        .map(([ship, count]) => `${ship}: ${formatCoordinateValue(count)}`)
                        .join('\n')
                    : '-';
                return `
                    <article class="coordinate-colony">
                        <h3 class="coordinate-colony-title">${escapeHtml(colony.coordinate || '-')}</h3>
                        <div class="coordinate-colony-details">
                            <div>
                                <span class="detail-label">Resources</span>
                                <span class="detail-value">Metal: ${escapeHtml(formatCoordinateValue(colony.metal))}</span>
                                <span class="detail-value">Crystal: ${escapeHtml(formatCoordinateValue(colony.crystal))}</span>
                                <span class="detail-value">Deuterium: ${escapeHtml(formatCoordinateValue(colony.deuterium))}</span>
                                <span class="detail-value">Energy: ${escapeHtml(formatCoordinateValue(colony.energy))}</span>
                            </div>
                            <div>
                                <span class="detail-label">Ships</span>
                                <span class="detail-value">${escapeHtml(ships)}</span>
                            </div>
                        </div>
                    </article>
                `;
            }).join('')
            : '';

        return `
            <div class="detail-tab-toolbar">
                <span class="detail-tab-caption">Coordinate data is fetched on demand from ${escapeHtml(inst.id)}</span>
                <div class="detail-tab-actions">
                    <button type="button" class="btn-primary btn-small" data-coordinates-action="load"
                        ${!inst.running || state.status === 'loading' ? 'disabled' : ''}>
                        ${state.status === 'loading' ? 'Loading...' : state.status === 'loaded' ? 'Refresh coordinates' : 'Load coordinates'}
                    </button>
                </div>
            </div>
            ${feedback}
            ${coordinates ? `
                <div class="coordinates-summary">
                    <div class="detail-item">
                        <span class="detail-label">Planets</span>
                        <span class="detail-value">${escapeHtml(formatCoordinateValue(coordinates.planetCount))}</span>
                    </div>
                    <div class="detail-item">
                        <span class="detail-label">Moons</span>
                        <span class="detail-value">${escapeHtml(formatCoordinateValue(coordinates.moonCount))}</span>
                    </div>
                </div>
                <div class="coordinates-colonies">${colonyItems}</div>
            ` : ''}
        `;
    }

    function renderCommandsTab(inst) {
        const state = commandsState.get(inst.id) || {
            status: 'idle',
            commands: [],
            selected: '',
            values: {},
            error: '',
            result: '',
            submitting: false
        };

        const selectedCommand = state.commands.find((command) => command.name === state.selected) || state.commands[0] || null;
        const commandFields = selectedCommand ? selectedCommand.fields || [] : [];
        const fieldMarkup = commandFields.length
            ? commandFields.map((field) => {
                const value = state.values[selectedCommand.name]?.[field.name] ?? '';
                return `
                    <label class="command-field">
                        <span class="command-field-label">${escapeHtml(field.label || field.name)}</span>
                        <span class="config-description-text">${escapeHtml(field.description || field.format || 'String value')}</span>
                        <input
                            type="text"
                            value="${escapeHtml(value)}"
                            data-command-field="${escapeHtml(selectedCommand.name)}:${escapeHtml(field.name)}"
                            placeholder="${escapeHtml(field.example || field.expressionHint || field.format || '')}"
                            ${state.submitting ? 'disabled' : ''}
                        />
                    </label>
                `;
            }).join('')
            : '<div class="loading">Select a command to show fields</div>';

        return `
            <div class="detail-tab-toolbar">
                <span class="detail-tab-caption">Available commands for ${escapeHtml(inst.id)}</span>
                <div class="detail-tab-actions">
                    <button type="button" class="btn-secondary btn-small" data-command-action="reload" ${state.status === 'loading' || state.submitting ? 'disabled' : ''}>
                        ${state.status === 'loading' ? 'Loading...' : 'Reload'}
                    </button>
                </div>
            </div>
            ${state.error ? `<div class="config-feedback is-error">${escapeHtml(state.error)}</div>` : ''}
            ${state.result ? `<div class="config-feedback is-success">${escapeHtml(state.result)}</div>` : ''}
            <div class="command-panel">
                <label class="command-picker">
                    <span class="command-field-label">Command</span>
                    <select data-command-select="true" ${state.status === 'loading' || state.submitting ? 'disabled' : ''}>
                        <option value="">Select command</option>
                        ${state.commands.map((command) => `
                            <option value="${escapeHtml(command.name)}" ${command.name === selectedCommand?.name ? 'selected' : ''}>${escapeHtml(command.label || command.name)}</option>
                        `).join('')}
                    </select>
                </label>
                <div class="command-fields">${fieldMarkup}</div>
                <button type="button" class="btn-primary" data-command-action="submit" ${!selectedCommand || state.submitting ? 'disabled' : ''}>
                    ${state.submitting ? 'Submitting...' : 'Submit recipe'}
                </button>
            </div>
        `;
    }

    async function loadCommands(instanceId) {
        const state = commandsState.get(instanceId) || {
            status: 'idle',
            commands: [],
            selected: '',
            values: {},
            error: '',
            result: '',
            submitting: false
        };
        state.status = 'loading';
        state.error = '';
        commandsState.set(instanceId, state);
        renderInstanceDetails();

        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(instanceId)}/commands`);
            const commands = Array.isArray(payload.commands) ? payload.commands : [];
            state.commands = commands;
            state.selected = commands.some((command) => command.name === state.selected)
                ? state.selected
                : (commands[0] ? commands[0].name : '');
            state.values = state.values || {};
            commands.forEach((command) => {
                if (!state.values[command.name]) {
                    state.values[command.name] = {};
                }
            });
            state.status = 'loaded';
            state.result = '';
            commandsState.set(instanceId, state);
        } catch (error) {
            state.status = 'error';
            state.error = error.message;
            commandsState.set(instanceId, state);
        }
        renderInstanceDetails();
    }

    async function submitCommandRecipe() {
        const inst = getSelectedInstance();
        if (!inst) {
            return;
        }
        const state = commandsState.get(inst.id) || {
            status: 'idle',
            commands: [],
            selected: '',
            values: {},
            error: '',
            result: '',
            submitting: false
        };
        const command = state.commands.find((item) => item.name === state.selected) || state.commands[0] || null;
        if (!command) {
            state.error = 'No command is selected';
            commandsState.set(inst.id, state);
            renderInstanceDetails();
            return;
        }

        const values = Object.fromEntries(
            (command.fields || []).map((field) => {
                const fieldKey = `${command.name}:${field.name}`;
                const input = instanceDetails.querySelector(`[data-command-field="${CSS.escape(fieldKey)}"]`);
                const nextValue = input ? input.value : (state.values[command.name]?.[field.name] ?? '');
                return [field.name, String(nextValue ?? '')];
            })
        );

        state.submitting = true;
        state.error = '';
        state.result = '';
        commandsState.set(inst.id, state);
        renderInstanceDetails();

        try {
            const response = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/commands`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ commandName: command.name, values })
            });
            state.submitting = false;
            const countText = response && response.generatedCount !== undefined && response.queuedCount !== undefined
                ? ` (${response.generatedCount} generated, ${response.queuedCount} queued)`
                : '';
            state.result = `${response && response.message ? response.message : 'Recipe submitted'}${countText}`;
            commandsState.set(inst.id, state);
        } catch (error) {
            state.submitting = false;
            state.error = error.message;
            commandsState.set(inst.id, state);
        }
        renderInstanceDetails();
    }

    async function loadCoordinates(instanceId) {
        const currentState = coordinatesState.get(instanceId);
        if (currentState && currentState.status === 'loading') {
            return;
        }
        coordinatesState.set(instanceId, { status: 'loading', colonies: [] });
        if (selectedInstance === instanceId && activeDetailsTab === 'coordinates') {
            renderInstanceDetails();
        }

        try {
            const pageSize = 25;
            const firstPage = await apiRequestJson(
                `/api/instances/${encodeURIComponent(instanceId)}/status/colonies?offset=0&limit=${pageSize}`
            );
            const colonies = [...(Array.isArray(firstPage.colonies) ? firstPage.colonies : [])];
            for (let offset = pageSize; offset < firstPage.total; offset += pageSize) {
                const page = await apiRequestJson(
                    `/api/instances/${encodeURIComponent(instanceId)}/status/colonies?offset=${offset}&limit=${pageSize}`
                );
                colonies.push(...(Array.isArray(page.colonies) ? page.colonies : []));
            }
            coordinatesState.set(instanceId, {
                status: 'loaded',
                details: { ...firstPage, colonies },
                colonies
            });
        } catch (error) {
            coordinatesState.set(instanceId, { status: 'error', error: error.message, colonies: [] });
        }

        if (selectedInstance === instanceId && activeDetailsTab === 'coordinates') {
            renderInstanceDetails();
        }
    }

    function formatCoordinateValue(value) {
        return value === null || value === undefined ? '-' : String(value);
    }

    function renderOverviewTab(inst) {
        const pidText = inst.pid && inst.pid !== -1 ? inst.pid : '-';
        const statusText = getInstanceStatusText(inst);
        const serverStatus = inst.serverStatus;
        const navigatorLastUpdate = serverStatus && serverStatus.navigatorStatus
            ? formatStatusTime(serverStatus.navigatorStatus.lastUpdate)
            : '';
        const activeThreads = serverStatus && serverStatus.activeThreads.length
            ? serverStatus.activeThreads.join('\n')
            : '-';
        const notifications = serverStatus && serverStatus.notifications
            ? serverStatus.notifications
            : '-';
        const propertiesText = inst.properties ? inst.properties : 'Properties file not found';
        const propertiesClass = inst.properties ? '' : 'detail-value-error';
        const importState = getPropertiesImportState(inst.id);
        const selectedFileName = importState.file ? importState.file.name : 'Using configured properties file';
        const managedThreads = renderManagedThreads(inst.id);

        return `
            <div class="detail-grid">
                <div class="detail-item">
                    <span class="detail-label">PID</span>
                    <span class="detail-value">${escapeHtml(pidText)}</span>
                </div>
                <div class="detail-item">
                    <span class="detail-label">Auto-start</span>
                    <div class="detail-value" data-time-scheduler></div>
                    <span class="config-feedback is-error" data-scheduler-error hidden></span>
                </div>
                <div class="detail-item">
                    <span class="detail-label">Database</span>
                    <span class="detail-value">${inst.databaseName ? escapeHtml(inst.databaseName) : '-'}</span>
                </div>
                <div class="detail-item">
                    <span class="detail-label">Properties</span>
                    <span class="detail-value ${propertiesClass}">${escapeHtml(propertiesText)}</span>
                    <div class="properties-import-controls">
                        <input type="file" accept=".properties" data-properties-file hidden>
                        <button type="button" class="btn-secondary btn-small" data-properties-action="choose" ${importState.pending ? 'disabled' : ''}>Choose file</button>
                        <span class="properties-import-file">${escapeHtml(selectedFileName)}</span>
                        <button type="button" class="btn-primary btn-small" data-properties-action="import" ${importState.pending ? 'disabled' : ''}>
                            ${importState.pending ? 'Importing...' : 'Import'}
                        </button>
                    </div>
                    <div class="properties-import-feedback ${importState.type === 'error' ? 'is-error' : 'is-success'}"
                         role="status" ${importState.message ? '' : 'hidden'}>${escapeHtml(importState.message)}</div>
                </div>
                <div class="detail-item detail-item-wide">
                    <span class="detail-label">Latest status${navigatorLastUpdate ? ` (${navigatorLastUpdate})` : ''}</span>
                    <span class="detail-value">${escapeHtml(statusText)}</span>
                </div>
                <div class="detail-item detail-item-wide">
                    <span class="detail-label">Active threads</span>
                    <span class="detail-value">${escapeHtml(activeThreads)}</span>
                </div>
                <div class="detail-item detail-item-wide">
                    <span class="detail-label">Command deque</span>
                    <span class="detail-value">${escapeHtml(serverStatus ? serverStatus.commandDeque : '-')}</span>
                </div>
                <div class="detail-item detail-item-wide">
                    <span class="detail-label">Notifications</span>
                    <span class="detail-value">${escapeHtml(notifications)}</span>
                </div>
            </div>
            ${managedThreads}
        `;
    }

    function getManagedThreadsState(instanceId) {
        if (!managedThreadsStates.has(instanceId)) {
            managedThreadsStates.set(instanceId, { threads: [], status: 'idle', error: '', version: 0 });
        }
        return managedThreadsStates.get(instanceId);
    }

    function renderManagedThreads(instanceId) {
        const state = getManagedThreadsState(instanceId);
        const statusText = state.status === 'loading' ? 'Refreshing managed threads...'
            : state.status === 'error' ? escapeHtml(state.error)
                : state.status === 'idle' ? 'Select Refresh to load managed threads.'
                    : state.threads.length ? '' : 'No managed threads.';
        const rows = state.threads.map((thread) => {
            const parameters = Object.entries(thread.parameters || {})
                .sort(([left], [right]) => left.localeCompare(right));
            const values = parameters.length
                ? `<dl class="managed-thread-parameters">${parameters.map(([key, value]) => `
                    <dt>${escapeHtml(key)}</dt><dd>${escapeHtml(value)}</dd>
                `).join('')}</dl>`
                : '<div class="managed-thread-empty">No parameters</div>';
            return `
                <details class="managed-thread">
                    <summary>
                        <span class="managed-thread-name">${escapeHtml(thread.name)}</span>
                        <span class="managed-thread-description">${escapeHtml(thread.description)}</span>
                    </summary>
                    ${values}
                </details>
            `;
        }).join('');

        return `
            <section class="managed-threads detail-item-wide" aria-label="Managed threads">
                <div class="managed-threads-header">
                    <span class="detail-label">MANAGEMENT THREADS</span>
                    <button type="button" class="btn-secondary btn-small" data-managed-threads-action="refresh"
                            ${state.status === 'loading' ? 'disabled' : ''}>
                        ${state.status === 'loading' ? 'Refreshing...' : 'Refresh'}
                    </button>
                </div>
                ${statusText ? `<div class="managed-threads-message ${state.status === 'error' ? 'is-error' : ''}"
                    role="status">${statusText}</div>` : ''}
                ${rows}
            </section>
        `;
    }

    async function loadManagedThreads(instanceId) {
        const state = getManagedThreadsState(instanceId);
        if (state.status === 'loading') return;
        const version = ++state.version;
        state.status = 'loading';
        state.error = '';
        if (selectedInstance === instanceId && activeDetailsTab === 'overview') renderInstanceDetails();
        try {
            const threads = await apiRequestJson(
                `/api/instances/${encodeURIComponent(instanceId)}/managed-threads`);
            if (version !== state.version) return;
            state.threads = Array.isArray(threads) ? threads : [];
            state.status = 'loaded';
        } catch (error) {
            if (version !== state.version) return;
            state.error = error.message || 'Managed threads could not be loaded.';
            state.status = 'error';
        } finally {
            if (version === state.version && selectedInstance === instanceId
                    && activeDetailsTab === 'overview') {
                renderInstanceDetails();
            }
        }
    }

    function getPropertiesImportState(instanceId) {
        if (!propertiesImportStates.has(instanceId)) {
            propertiesImportStates.set(instanceId, { file: null, pending: false, message: '', type: '' });
        }
        return propertiesImportStates.get(instanceId);
    }

    function showPropertiesImportMessage(instanceId, message, type) {
        const state = getPropertiesImportState(instanceId);
        if (state.messageTimer) {
            clearTimeout(state.messageTimer);
        }
        state.message = message;
        state.type = type;
        state.messageTimer = setTimeout(() => {
            state.message = '';
            state.type = '';
            state.messageTimer = null;
            if (selectedInstance === instanceId && activeDetailsTab === 'overview') {
                renderInstanceDetails();
            }
        }, 4000);
    }

    async function importProperties() {
        const inst = getSelectedInstance();
        if (!inst) return;
        const state = getPropertiesImportState(inst.id);
        if (state.pending) return;

        state.pending = true;
        renderInstanceDetails();
        try {
            const formData = new FormData();
            if (state.file) {
                formData.append('file', state.file);
            } else {
                formData.append('source', 'configured-properties');
            }
            const result = await apiRequestJson(
                `/api/instances/${encodeURIComponent(inst.id)}/configs/import`,
                { method: 'POST', body: formData }
            );
            state.file = null;
            showPropertiesImportMessage(inst.id, `Imported ${result.importedCount} configuration entries`, 'success');
        } catch (error) {
            showPropertiesImportMessage(inst.id, error.message, 'error');
        } finally {
            state.pending = false;
            if (selectedInstance === inst.id && activeDetailsTab === 'overview') {
                renderInstanceDetails();
            }
        }
    }

    function formatStatusTime(timestamp) {
        if (!timestamp) {
            return '';
        }
        const time = timestamp.split('T')[1];
        if (!time || !/^\d{2}:\d{2}:\d{2}/.test(time)) {
            return '';
        }
        return time.substring(0, 8);
    }

    function renderConfigsTab(inst) {
        const feedback = configState.bannerMessage
            ? `<div class="config-feedback ${configState.bannerType === 'error' ? 'is-error' : 'is-success'}">${escapeHtml(configState.bannerMessage)}</div>`
            : '';

        let body = '';
        if (configState.status === 'loading') {
            body = '<div class="loading">Loading configs...</div>';
        } else if (configState.status === 'error') {
            body = `<div class="config-feedback is-error">${escapeHtml(configState.error)}</div>`;
        } else if (configState.status === 'loaded' && configState.configs.length === 0 && configState.modules.length === 0) {
            body = '<div class="loading">No configs configured</div>';
        } else if (configState.status === 'loaded') {
            body = renderConfigGroups(configState.configs);
        } else {
            body = '<div class="loading">Open this tab to load configs</div>';
        }

        return `
            <div class="detail-tab-toolbar">
                <span class="detail-tab-caption">Runtime configuration for ${escapeHtml(inst.id)}</span>
                <div class="detail-tab-actions">
                    <button type="button" class="btn-secondary btn-small" data-config-action="refresh" ${configState.status === 'loading' ? 'disabled' : ''}>
                        ${configState.status === 'loading' ? 'Loading...' : 'Refresh'}
                    </button>
                    <button type="button" class="btn-secondary btn-small" data-config-action="export">Export</button>
                    <button type="button" class="btn-primary btn-small" data-config-action="add-thread">Add thread</button>
                </div>
            </div>
            ${feedback}
            ${body}
        `;
    }

    function renderConfigGroups(configs) {
        const modules = new Map();

        configs.forEach((config) => {
            const moduleName = normalizeModuleDisplayName(config.module);
            if (!modules.has(moduleName)) {
                modules.set(moduleName, new Map());
            }

            const threads = modules.get(moduleName);
            const threadName = config.thread || '(no thread)';
            if (!threads.has(threadName)) {
                threads.set(threadName, []);
            }

            threads.get(threadName).push(config);
        });

        const moduleDefinitions = new Map(
            (Array.isArray(configState.modules) ? configState.modules : [])
                .map((module) => [normalizeModuleDisplayName(module.name), module])
        );

        const moduleNames = new Set([
            ...modules.keys(),
            ...moduleDefinitions.keys()
        ]);

        const moduleMarkup = [...moduleNames]
            .sort((a, b) => a.localeCompare(b))
            .map((moduleName) => {
                const threads = modules.get(moduleName) || new Map();
                const module = moduleDefinitions.get(moduleName);
                const moduleExpanded = expandedConfigModules.has(getConfigModuleExpansionKey(moduleName));
                return `
                    <section class="config-module-card">
                        <div class="config-module-header">
                            <div class="config-module-heading">
                                <button type="button" class="config-disclosure-button" data-config-action="toggle-module" data-module-name="${escapeHtml(moduleName)}" aria-expanded="${moduleExpanded}" aria-label="${moduleExpanded ? 'Collapse' : 'Expand'} module ${escapeHtml(moduleName)}">
                                    <span class="config-disclosure-icon" aria-hidden="true"></span>
                                </button>
                                <div class="config-module-title">${escapeHtml(moduleName)}</div>
                            </div>
                            <div class="config-header-actions">
                                <button type="button" class="btn-secondary btn-small" data-config-action="open-add-config" data-module-name="${escapeHtml(module?.name || moduleName)}" data-thread-name="">Add config</button>
                                <button type="button" class="btn-danger btn-small" data-config-action="delete-module" data-module-name="${escapeHtml(moduleName)}" ${configState.pendingMutation === `module-delete:${moduleName}` ? 'disabled' : ''}>${configState.pendingMutation === `module-delete:${moduleName}` ? '<span class="config-spinner"></span>Deleting...' : 'Delete module'}</button>
                            </div>
                        </div>
                        <div class="config-thread-list" ${moduleExpanded ? '' : 'hidden'}>
                            ${module ? renderModuleSettings(module) : ''}
                            ${[...threads.entries()]
                                .sort((a, b) => a[0].localeCompare(b[0]))
                                .map(([threadName, items]) => renderConfigThread(moduleName, threadName, items))
                                .join('')}
                        </div>
                    </section>
                `;
            })
            .join('');

        return `<div class="config-groups">${moduleMarkup}</div>`;
    }

    function getConfigModuleExpansionKey(moduleName) {
        return JSON.stringify([configState.instanceId, moduleName]);
    }

    function getConfigThreadExpansionKey(moduleName, threadName) {
        return JSON.stringify([configState.instanceId, moduleName, threadName]);
    }

    function renderModuleSettings(module) {
        const moduleName = module.name || '';
        const configs = Array.isArray(module.configs) ? module.configs : [];
        const fields = configs
            .slice()
            .sort((a, b) => String(a.key).localeCompare(String(b.key)))
            .map((config) => renderConfigRow({
                ...config,
                module: moduleName,
                thread: 'main'
            }))
            .join('');
        return `
            <section class="config-thread-card config-module-settings-card">
                <div class="config-thread-header">
                    <div class="config-thread-title">Module settings</div>
                </div>
                <div class="config-thread-body">${fields}</div>
            </section>
        `;
    }

    function renderConfigThread(moduleName, threadName, configs) {
        const threadExpanded = expandedConfigThreads.has(getConfigThreadExpansionKey(moduleName, threadName));
        const description = configs.find((config) => config.threadDescription)?.threadDescription || '';
        const threadDefinition = (configState.threadDefinitions || []).find((definition) =>
            (definition.name || definition.thread) === threadName
            && (definition.module || moduleName) === moduleName
        );
        const threadType = configs.find((config) => config.threadType)?.threadType
            || threadDefinition?.type
            || '';
        const helpIcon = description
            ? `<span class="config-help-icon" title="${escapeHtml(description)}">?</span>`
            : '';
        return `
            <section class="config-thread-card">
                <div class="config-thread-header">
                    <div class="config-thread-title">
                        <button type="button" class="config-disclosure-button" data-config-action="toggle-thread" data-module-name="${escapeHtml(moduleName)}" data-thread-name="${escapeHtml(threadName)}" aria-expanded="${threadExpanded}" aria-label="${threadExpanded ? 'Collapse' : 'Expand'} thread ${escapeHtml(threadName)}">
                            <span class="config-disclosure-icon" aria-hidden="true"></span>
                        </button>
                        ${escapeHtml(threadName)}
                        ${threadType ? `<span class="config-thread-type" title="Thread type">${escapeHtml(threadType)}</span>` : ''}
                        ${helpIcon}
                    </div>
                    <div class="config-header-actions">
                        <button type="button" class="btn-secondary btn-small" data-config-action="open-add-config" data-module-name="${escapeHtml(moduleName)}" data-thread-name="${escapeHtml(threadName)}">Add config</button>
                        <button type="button" class="btn-secondary btn-small" data-config-action="change-thread-module" data-module-name="${escapeHtml(moduleName)}" data-thread-name="${escapeHtml(threadName)}" ${configState.pendingMutation === `thread-module:${moduleName}:${threadName}` ? 'disabled' : ''}>${configState.pendingMutation === `thread-module:${moduleName}:${threadName}` ? '<span class="config-spinner"></span>Moving...' : 'Change module'}</button>
                        <button type="button" class="btn-danger btn-small" data-config-action="delete-thread" data-module-name="${escapeHtml(moduleName)}" data-thread-name="${escapeHtml(threadName)}" ${configState.pendingMutation === `thread-delete:${moduleName}:${threadName}` ? 'disabled' : ''}>${configState.pendingMutation === `thread-delete:${moduleName}:${threadName}` ? '<span class="config-spinner"></span>Deleting...' : 'Delete thread'}</button>
                    </div>
                </div>
                <div class="config-thread-body" ${threadExpanded ? '' : 'hidden'}>
                    ${configs
                        .slice()
                        .sort((a, b) => String(a.key).localeCompare(String(b.key)))
                        .map((config) => renderConfigRow(config))
                        .join('')}
                </div>
            </section>
        `;
    }

    function renderConfigRow(config) {
        const rowKey = getConfigRowKey(config);
        const pendingAction = configState.pendingActions[rowKey] || '';
        const dirtyValue = Object.prototype.hasOwnProperty.call(configState.dirtyValues, rowKey)
            ? configState.dirtyValues[rowKey]
            : config.value ?? '';
        const isChanged = String(dirtyValue) !== String(config.value ?? '');
        const isBusy = pendingAction !== '';
        return `
            <div class="config-row-shell" data-row-key="${escapeHtml(rowKey)}">
                <div class="config-row">
                    <div class="config-key">
                        <span class="config-key-name">${escapeHtml(config.key)} <span class="config-help-icon" title="${escapeHtml(config.description || 'No description available')}">?</span></span>
                    </div>
                    <div>
                        <input
                            type="text"
                            class="config-value-input"
                            data-config-input="${escapeHtml(rowKey)}"
                            value="${escapeHtml(dirtyValue)}"
                            ${isBusy ? 'disabled' : ''}
                        />
                    </div>
                    <div class="config-row-actions">
                        <button
                            type="button"
                            class="btn-secondary btn-small config-type-button"
                            data-config-action="open-config-modal"
                            data-row-key="${escapeHtml(rowKey)}"
                            title="Open ${escapeHtml(getConfigTypeLabel(config.type))} editor"
                            ${isBusy ? 'disabled' : ''}
                        >${escapeHtml(getConfigTypeLabel(config.type))}</button>
                    </div>
                    <div class="config-row-actions">
                        <button
                            type="button"
                            class="btn-primary btn-small"
                            data-config-action="save-row"
                            data-row-key="${escapeHtml(rowKey)}"
                            ${!isChanged || isBusy ? 'disabled' : ''}
                        >
                            ${pendingAction === 'saving' ? '<span class="config-spinner"></span>Saving...' : 'Save'}
                        </button>
                    </div>
                    <div class="config-row-actions">
                        <button
                            type="button"
                            class="btn-danger btn-small"
                            data-config-action="delete-row"
                            data-row-key="${escapeHtml(rowKey)}"
                            ${isBusy ? 'disabled' : ''}
                        >
                            ${pendingAction === 'deleting' ? 'Deleting...' : 'Delete'}
                        </button>
                    </div>
                </div>
                ${configState.rowErrors[rowKey] ? `<div class="config-row-error">${escapeHtml(configState.rowErrors[rowKey])}</div>` : ''}
            </div>
        `;
    }

    function normalizeModuleDisplayName(moduleName) {
        const trimmed = String(moduleName ?? '').trim();
        return trimmed ? trimmed : 'General';
    }

    function getConfigTypeLabel(type) {
        if (!type) {
            return 'String';
        }
        const normalized = typeof type === 'string'
            ? type
            : (type.name || type.typeName || type.value || '');
        if (!normalized || normalized === 'String' || normalized.endsWith('.String')) {
            return 'String';
        }
        if (/ship.?map/i.test(normalized)) {
            return 'Ships';
        }
        if (/schedule|timescheduler/i.test(normalized)) {
            return 'Schedule';
        }
        if (/duration/i.test(normalized)) {
            return 'Duration';
        }
        const lastSeparator = Math.max(normalized.lastIndexOf('.'), normalized.lastIndexOf('$'));
        return lastSeparator >= 0 ? normalized.slice(lastSeparator + 1) : normalized;
    }

    function getConfigRowKey(config) {
        return `${config.module ?? ''}::${config.thread ?? ''}::${config.key ?? ''}`;
    }

    function findConfigByRowKey(rowKey) {
        const config = configState.configs.find((item) => getConfigRowKey(item) === rowKey);
        if (config) {
            return config;
        }

        for (const module of configState.modules || []) {
            const moduleConfig = (module.configs || [])
                .map((item) => ({ ...item, module: module.name, thread: 'main' }))
                .find((item) => getConfigRowKey(item) === rowKey);
            if (moduleConfig) {
                return moduleConfig;
            }
        }

        return null;
    }

    function setConfigBanner(message, type) {
        configState.bannerMessage = message;
        configState.bannerType = type;
    }

    async function apiRequestJson(url, options = {}) {
        const response = await fetch(url, options);
        const rawText = await response.text();
        let payload = null;

        if (rawText) {
            try {
                payload = JSON.parse(rawText);
            } catch (error) {
                payload = rawText;
            }
        }

        if (!response.ok) {
            const message = payload && typeof payload === 'object'
                ? payload.error || payload.message || `HTTP ${response.status}: ${response.statusText}`
                : rawText || `HTTP ${response.status}: ${response.statusText}`;
            throw new Error(message);
        }

        return payload;
    }

    async function executeConfirmedMutation(pendingKey, operation, successMessage) {
        configState.pendingMutation = pendingKey;
        renderInstanceDetails();
        try {
            await operation();
            await loadConfigs(true);
            configState.pendingMutation = '';
            setConfigBanner(successMessage, 'success');
            renderInstanceDetails();
        } catch (error) {
            configState.pendingMutation = '';
            if (/timed out/i.test(error.message)) {
                await loadConfigs(true);
                setConfigBanner('Instance did not respond to the configuration operation; configuration refreshed', 'error');
            } else {
                setConfigBanner(error.message, 'error');
            }
            renderInstanceDetails();
        }
    }

    function openAddConfigModal(moduleName, threadName) {
        addConfigContext = { moduleName, threadName: threadName || '' };
        document.getElementById('addConfigModalTitle').textContent = threadName
            ? `Add config to ${threadName}`
            : `Add module config to ${moduleName}`;
        addConfigKey.value = '';
        addConfigValue.value = '';
        addConfigModalFeedback.hidden = true;
        addConfigModalFeedback.textContent = '';
        confirmAddConfigBtn.disabled = false;
        addConfigModal.hidden = false;
        requestAnimationFrame(() => addConfigKey.focus());
    }

    function closeAddConfigModal() {
        addConfigContext = null;
        addConfigModal.hidden = true;
    }

    async function submitAddConfig() {
        const inst = getSelectedInstance();
        if (!inst || !addConfigContext) {
            return;
        }

        const key = addConfigKey.value.trim();
        const value = addConfigValue.value;
        if (!key) {
            addConfigModalFeedback.textContent = 'Key is required';
            addConfigModalFeedback.className = 'config-feedback is-error';
            addConfigModalFeedback.hidden = false;
            addConfigKey.focus();
            return;
        }

        confirmAddConfigBtn.disabled = true;
        addConfigModalFeedback.hidden = true;
        const entry = {
            module: addConfigContext.moduleName,
            thread: addConfigContext.threadName || 'main',
            key,
            value
        };

        try {
            await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/configs`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ configs: [entry] })
            });
            closeAddConfigModal();
            await loadConfigs(true);
            setConfigBanner(`Config "${key}" added`, 'success');
            renderInstanceDetails();
        } catch (error) {
            confirmAddConfigBtn.disabled = false;
            addConfigModalFeedback.textContent = error.message;
            addConfigModalFeedback.className = 'config-feedback is-error';
            addConfigModalFeedback.hidden = false;
        }
    }

    async function changeThreadModule(moduleName, threadName) {
        const inst = getSelectedInstance();
        if (!inst) return;
        const destination = window.prompt(`Move thread "${threadName}" to module`, moduleName);
        if (destination === null || !destination.trim()) return;
        await executeConfirmedMutation(
            `thread-module:${moduleName}:${threadName}`,
            () => apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/thread-module`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    config: { module: moduleName, thread: threadName, key: '', value: '' },
                    module: destination.trim()
                })
            }),
            `Thread "${threadName}" moved to module "${destination.trim()}"`
        );
    }

    async function deleteThread(moduleName, threadName) {
        const inst = getSelectedInstance();
        if (!inst) return;
        if (!window.confirm(`Delete thread "${threadName}" and all its configs?`)) return;
        await executeConfirmedMutation(
            `thread-delete:${moduleName}:${threadName}`,
            () => apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/thread`, {
                method: 'DELETE',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ module: moduleName, thread: threadName, key: '', value: '' })
            }),
            `Thread "${threadName}" deleted`
        );
    }

    async function deleteModule(moduleName) {
        const inst = getSelectedInstance();
        if (!inst) return;
        if (!window.confirm(`Delete module "${moduleName}" and all its threads and configs?`)) return;
        await executeConfirmedMutation(
            `module-delete:${moduleName}`,
            () => apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/module`, {
                method: 'DELETE',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ module: moduleName, thread: 'main', key: '', value: '' })
            }),
            `Module "${moduleName}" deleted`
        );
    }

    async function exportConfigs() {
        const inst = getSelectedInstance();
        if (!inst) return;
        const enteredPath = window.prompt('Export configuration to:', 'export.properties');
        if (enteredPath === null) return;

        try {
            configState.pendingMutation = 'export';
            renderInstanceDetails();
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/configs/export`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ 'export-config': enteredPath.trim() || 'export.properties' })
            });
            setConfigBanner(`Configuration exported to ${payload.path || 'export.properties'}`, 'success');
        } catch (error) {
            setConfigBanner(error.message, 'error');
        } finally {
            configState.pendingMutation = null;
            renderInstanceDetails();
        }
    }

    async function loadConfigs(forceReload = false) {
        const inst = getSelectedInstance();
        if (!inst) {
            return;
        }

        if (!forceReload
                && configState.instanceId === inst.id
                && (configState.status === 'loading' || configState.status === 'loaded')) {
            return;
        }

        resetConfigState(inst.id);
        configState.status = 'loading';
        renderInstanceDetails();

        try {
            const endpoint = forceReload ? 'thread-configurations' : 'configs';
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/${endpoint}`);
            configState.status = 'loaded';
            configState.modules = forceReload && Array.isArray(payload.modules) ? payload.modules : [];
            configState.threadDefinitions = forceReload && Array.isArray(payload.definitions)
                ? payload.definitions
                : [];
            configState.configs = forceReload
                ? (Array.isArray(payload.definitions)
                    ? payload.definitions.flatMap((definition) => (
                        Array.isArray(definition.configs)
                            ? definition.configs.map((config) => ({
                                ...config,
                                module: config.module ?? definition.module ?? '',
                                thread: config.thread ?? definition.name ?? definition.type ?? '',
                                threadDescription: definition.description || '',
                                threadType: definition.type || ''
                            }))
                            : []
                    ))
                    : [])
                : (Array.isArray(payload.configs) ? payload.configs : []);
            setConfigBanner(forceReload ? 'Runtime thread configurations refreshed' : '', forceReload ? 'success' : '');
        } catch (error) {
            configState.status = 'error';
            configState.error = error.message;
        }

        renderInstanceDetails();
    }

    async function saveConfigRow(rowKey) {
        const inst = getSelectedInstance();
        const config = findConfigByRowKey(rowKey);
        if (!inst || !config) {
            return;
        }

        const updatedValue = Object.prototype.hasOwnProperty.call(configState.dirtyValues, rowKey)
            ? configState.dirtyValues[rowKey]
            : config.value ?? '';

        if (String(updatedValue) === String(config.value ?? '')) {
            return;
        }

        if (!String(config.module ?? '').trim()
                || !String(config.thread ?? '').trim()
                || !String(config.key ?? '').trim()) {
            configState.rowErrors[rowKey] = 'Config requires module, thread, and key';
            setConfigBanner('Config is missing module, thread, or key', 'error');
            renderInstanceDetails();
            return;
        }

        configState.pendingActions[rowKey] = 'saving';
        delete configState.rowErrors[rowKey];
        renderInstanceDetails();

        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/configs`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    configs: [{
                        module: String(config.module ?? ''),
                        thread: String(config.thread ?? ''),
                        key: String(config.key ?? ''),
                        value: String(updatedValue ?? '')
                    }]
                })
            });

            const returnedConfigs = Array.isArray(payload.configs) ? payload.configs : [];
            const savedConfig = returnedConfigs.find((item) =>
                item.module === config.module
                && item.thread === config.thread
                && item.key === config.key);
            if (!savedConfig) {
                throw new Error('Worker did not confirm the saved config');
            }

            await loadConfigs(true);
            delete configState.pendingActions[rowKey];
            configState.dirtyValues = {};
            configState.rowErrors = {};
            setConfigBanner('Config saved and configuration refreshed', 'success');
        } catch (error) {
            delete configState.pendingActions[rowKey];
            configState.rowErrors[rowKey] = error.message;
            setConfigBanner(error.message, 'error');

            if (/timed out/i.test(error.message)) {
                await loadConfigs(true);
                setConfigBanner('Instance did not respond to config edit; configuration refreshed', 'error');
            }
        }

        renderInstanceDetails();
    }

    async function deleteConfigRow(rowKey) {
        const inst = getSelectedInstance();
        const config = findConfigByRowKey(rowKey);
        if (!inst || !config) {
            return;
        }

        if (!window.confirm(`Delete config "${config.key}" from thread "${config.thread}"?`)) {
            return;
        }

        configState.pendingActions[rowKey] = 'deleting';
        delete configState.rowErrors[rowKey];
        renderInstanceDetails();

        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/configs`, {
                method: 'DELETE',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    configs: [config]
                })
            });

            await loadConfigs(true);
            delete configState.pendingActions[rowKey];
            configState.dirtyValues = {};
            configState.rowErrors = {};
            setConfigBanner('Config deleted and configuration refreshed', 'success');
        } catch (error) {
            delete configState.pendingActions[rowKey];
            configState.rowErrors[rowKey] = error.message;
            setConfigBanner(error.message, 'error');

            if (/timed out/i.test(error.message)) {
                await loadConfigs(true);
                setConfigBanner('Instance did not respond to config deletion; configuration refreshed', 'error');
            }
        }

        renderInstanceDetails();
    }

    async function openAddThreadModal() {
        const inst = getSelectedInstance();
        if (!inst) {
            return;
        }

        configState.definitionsStatus = 'loading';
        configState.definitionsError = '';
        configState.modalThread = '';
        configState.modalThreadName = '';
        configState.modalExistingModule = 'global';
        configState.modalNewModule = '';
        configState.modalValues = {};
        configState.modalError = '';
        configState.modalSaving = false;
        configThreadModalSubtitle.textContent = `Instance: ${inst.id}`;
        configThreadModal.hidden = false;
        renderConfigThreadModal();

        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/thread-configurations`);
            configState.availableTypes = Array.isArray(payload.availableTypes) ? payload.availableTypes : [];
            configState.definitions = Array.isArray(payload.availableTypes)
                ? payload.availableTypes.map((type) => ({ name: type, type, configs: [] }))
                : [];
            configState.definitionsStatus = 'loaded';
            configState.modalThread = getAvailableThreads()[0] || '';
        } catch (error) {
            configState.definitionsStatus = 'error';
            configState.definitionsError = error.message;
        }

        renderConfigThreadModal();
    }

    function closeConfigThreadModal() {
        configThreadModal.hidden = true;
        configThreadExistingModule.innerHTML = '';
        configThreadNewModule.value = '';
        configThreadSelect.innerHTML = '';
        if (configThreadName) configThreadName.value = '';
        configThreadDefinitionFields.innerHTML = '';
        configThreadModalMessage.hidden = true;
        configThreadModalMessage.textContent = '';
        configState.definitionsStatus = 'idle';
        configState.definitionsError = '';
        configState.modalThread = '';
        configState.modalThreadName = '';
        configState.modalExistingModule = 'global';
        configState.modalNewModule = '';
        configState.modalValues = {};
        configState.modalError = '';
        configState.modalSaving = false;
    }

    function renderGlobalSettingsFeedback(message, type = '') {
        if (!message) {
            globalSettingsFeedback.hidden = true;
            globalSettingsFeedback.textContent = '';
            globalSettingsFeedback.className = 'config-feedback';
            return;
        }

        globalSettingsFeedback.hidden = false;
        globalSettingsFeedback.textContent = message;
        globalSettingsFeedback.className = `config-feedback ${type === 'error' ? 'is-error' : 'is-success'}`;
    }

    async function openGlobalSettings() {
        try {
            const response = await fetch('/api/instances/settings');
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }
            const settings = await response.json();
            const fields = {
                browserAutoOpen: document.getElementById('settingsBrowserAutoOpen'),
                webSocketDebug: document.getElementById('settingsWebSocketDebug'),
                instancesDir: document.getElementById('settingsInstancesDir'),
                startPropertiesDir: document.getElementById('settingsStartPropertiesDir'),
                templatesDir: document.getElementById('settingsTemplatesDir'),
                workerJar: document.getElementById('settingsWorkerJar'),
                monitorInterval: document.getElementById('settingsMonitorInterval'),
                disconnectTimeout: document.getElementById('settingsDisconnectTimeout'),
                serverPort: document.getElementById('settingsServerPort'),
                discordBotToken: document.getElementById('settingsDiscordBotToken')
            };
            fields.browserAutoOpen.checked = !!settings.browserAutoOpen;
            fields.webSocketDebug.checked = !!settings.webSocketDebug;
            fields.instancesDir.value = settings.instancesDir || '';
            fields.startPropertiesDir.value = settings.startPropertiesDir || '';
            fields.templatesDir.value = settings.templatesDir || '';
            fields.workerJar.value = settings.workerJar || '';
            fields.monitorInterval.value = settings.autoStartIntervalMs ?? 5000;
            fields.disconnectTimeout.value = settings.workerDisconnectTimeoutMs ?? 30000;
            fields.serverPort.value = settings.serverPort ?? 8080;
            fields.discordBotToken.value = settings.discordBotToken || '';
            renderGlobalSettingsFeedback('');
            globalSettingsModal.hidden = false;
        } catch (error) {
            renderGlobalSettingsFeedback(error.message, 'error');
            globalSettingsModal.hidden = false;
        }
    }

    function closeGlobalSettings() {
        globalSettingsModal.hidden = true;
        renderGlobalSettingsFeedback('');
    }

    async function saveGlobalSettings(event) {
        event.preventDefault();
        const payload = {
            browserAutoOpen: document.getElementById('settingsBrowserAutoOpen').checked,
            webSocketDebug: document.getElementById('settingsWebSocketDebug').checked,
            instancesDir: document.getElementById('settingsInstancesDir').value.trim(),
            startPropertiesDir: document.getElementById('settingsStartPropertiesDir').value.trim(),
            templatesDir: document.getElementById('settingsTemplatesDir').value.trim(),
            workerJar: document.getElementById('settingsWorkerJar').value.trim(),
            autoStartIntervalMs: Number(document.getElementById('settingsMonitorInterval').value),
            workerDisconnectTimeoutMs: Number(document.getElementById('settingsDisconnectTimeout').value),
            serverPort: Number(document.getElementById('settingsServerPort').value),
            discordBotToken: document.getElementById('settingsDiscordBotToken').value.trim()
        };

        try {
            const response = await fetch('/api/instances/settings', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(payload)
            });

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const savedSettings = await response.json();
            renderGlobalSettingsFeedback('Settings saved and applied.', 'success');
            if (savedSettings.serverPort) {
                document.getElementById('settingsServerPort').value = savedSettings.serverPort;
            }
            setTimeout(() => closeGlobalSettings(), 600);
        } catch (error) {
            renderGlobalSettingsFeedback(error.message, 'error');
        }
    }

    function getAvailableModules() {
        const modules = [...new Map([
            ['global', 'Global'],
            ...configState.configs.map((config) => [
                String(config.module ?? ''),
                normalizeModuleDisplayName(config.module)
            ])
        ].filter(([value]) => String(value).trim())).entries()]
            .sort((a, b) => a[1].localeCompare(b[1]));
        return modules;
    }

    function getAvailableThreads() {
        return [...new Set(configState.definitions
            .map((definition) => String(definition.type ?? definition.thread ?? definition.name ?? '').trim())
            .filter(Boolean))]
            .sort((a, b) => a.localeCompare(b));
    }

    function getSelectedThreadDefinitions() {
        const threadDefinition = configState.definitions.find((definition) =>
            String(definition.type ?? definition.thread ?? definition.name ?? '') === configState.modalThread
        );
        if (!threadDefinition) {
            return [];
        }
        return (Array.isArray(threadDefinition.configs) ? threadDefinition.configs : [])
            .map((definition) => ({ ...definition, thread: configState.modalThread }))
            .sort((a, b) => String(a.key).localeCompare(String(b.key)));
    }

    function renderConfigThreadModal() {
        if (configThreadExistingModule.value) {
            configState.modalExistingModule = configThreadExistingModule.value;
        } else if (!configState.modalExistingModule) {
            configState.modalExistingModule = 'global';
        }
        configState.modalNewModule = configThreadNewModule.value;
        configState.modalThreadName = configThreadName.value;
        configThreadDefinitionFields.querySelectorAll('[data-thread-config-key]').forEach((input) => {
            configState.modalValues[input.dataset.threadConfigKey] = input.value;
        });

        const modules = getAvailableModules();
        configThreadExistingModule.innerHTML = modules
            .map(([value, label]) => `<option value="${escapeHtml(value)}">${escapeHtml(label)}</option>`)
            .join('');
        configThreadExistingModule.value = configState.modalExistingModule;
        configThreadNewModule.value = configState.modalNewModule;
        configThreadName.value = configState.modalThreadName;

        if (configState.definitionsStatus === 'loading') {
            configThreadSelect.innerHTML = '<option value="">Loading threads...</option>';
            configThreadSelect.disabled = true;
            configThreadDefinitionFields.innerHTML = '<div class="loading">Loading config definitions...</div>';
            saveConfigThreadBtn.disabled = true;
            renderConfigThreadModalMessage('', '');
            return;
        }

        if (configState.definitionsStatus === 'error') {
            configThreadSelect.innerHTML = '<option value="">No threads available</option>';
            configThreadSelect.disabled = true;
            configThreadDefinitionFields.innerHTML = '';
            saveConfigThreadBtn.disabled = true;
            renderConfigThreadModalMessage(configState.definitionsError, 'error');
            return;
        }

        const threads = getAvailableThreads();
        configThreadSelect.innerHTML = threads.length
            ? threads.map((thread) => `<option value="${escapeHtml(thread)}" ${thread === configState.modalThread ? 'selected' : ''}>${escapeHtml(thread)}</option>`).join('')
            : '<option value="">No threads available</option>';
        configThreadSelect.disabled = !threads.length || configState.modalSaving;

        configThreadDefinitionFields.innerHTML = '';
        saveConfigThreadBtn.disabled = !configState.modalThread
            || !String(configState.modalThreadName).trim()
            || configState.modalSaving;

        if (configState.modalSaving) {
            saveConfigThreadBtn.textContent = 'Saving...';
            saveConfigThreadBtn.disabled = true;
        } else {
            saveConfigThreadBtn.textContent = 'Save thread';
        }

        renderConfigThreadModalMessage(configState.modalError, configState.modalError ? 'error' : '');
    }

    function renderConfigThreadModalMessage(message, type) {
        if (!message) {
            configThreadModalMessage.hidden = true;
            configThreadModalMessage.textContent = '';
            configThreadModalMessage.className = 'config-feedback';
            return;
        }

        configThreadModalMessage.hidden = false;
        configThreadModalMessage.textContent = message;
        configThreadModalMessage.className = `config-feedback ${type === 'error' ? 'is-error' : 'is-success'}`;
    }

    async function saveThreadConfigs(event) {
        event.preventDefault();

        const inst = getSelectedInstance();
        if (!inst) {
            return;
        }

        const newModule = configThreadNewModule.value.trim();
        const existingModule = configThreadExistingModule.value;
        const moduleName = newModule || existingModule;

        if (!moduleName.trim()) {
            configState.modalError = 'Module is required';
            renderConfigThreadModal();
            return;
        }

        if (!configState.modalThread) {
            configState.modalError = 'Thread type is required';
            renderConfigThreadModal();
            return;
        }

        const threadName = configThreadName.value.trim();
        if (!threadName) {
            configState.modalError = 'Thread name is required';
            renderConfigThreadModal();
            return;
        }


        configState.modalSaving = true;
        configState.modalError = '';
        renderConfigThreadModal();

        try {
            const payload = await apiRequestJson(`/api/instances/${encodeURIComponent(inst.id)}/configs`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    configs: [{
                        module: moduleName.trim(),
                        thread: threadName,
                        key: 'type',
                        value: configState.modalThread,
                        temporary: false,
                        description: 'Thread type'
                    }]
                })
            });

            configState.status = 'loaded';
            configState.configs = Array.isArray(payload.definitions)
                ? payload.definitions.flatMap((definition) => Array.isArray(definition.configs)
                    ? definition.configs.map((config) => ({
                        ...config,
                        module: config.module ?? definition.module ?? '',
                        thread: config.thread ?? definition.name ?? definition.type ?? '',
                        threadDescription: definition.description || '',
                        threadType: definition.type || ''
                    }))
                    : [])
                : [];
            configState.dirtyValues = {};
            configState.rowErrors = {};
            configState.pendingActions = {};
            closeConfigThreadModal();
            await loadConfigs(true);
            setConfigBanner('Thread created with default values', 'success');
        } catch (error) {
            configState.modalSaving = false;
            configState.modalError = error.message;
            renderConfigThreadModal();
            setConfigBanner(error.message, 'error');
        }
    }

    function openPlaceholderModal(instanceId, placeholders, templateName, defaultValues = {}, creationData = {}) {
        pendingInstanceCreation = {
            instanceId,
            placeholders,
            creationData
        };

        placeholderModalSubtitle.textContent = `Template: ${templateName}`;
        placeholderFields.innerHTML = '';
        placeholders.forEach((placeholder) => {
            const label = document.createElement('label');
            label.className = 'placeholder-field';
            label.htmlFor = `placeholder-${placeholder}`;

            const text = document.createElement('span');
            text.textContent = placeholder;

            const input = document.createElement('input');
            input.type = 'text';
            input.id = `placeholder-${placeholder}`;
            input.dataset.placeholderName = placeholder;
            if (Object.prototype.hasOwnProperty.call(defaultValues, placeholder)) {
                input.value = defaultValues[placeholder];
            }

            label.appendChild(text);
            label.appendChild(input);
            placeholderFields.appendChild(label);
        });

        placeholderModal.hidden = false;
        const firstInput = placeholderFields.querySelector('input');
        if (firstInput) {
            firstInput.focus();
        }
    }

    function closePlaceholderModal() {
        pendingInstanceCreation = null;
        placeholderFields.innerHTML = '';
        placeholderModalSubtitle.textContent = '';
        placeholderModal.hidden = true;
    }

    function closeInstanceMenu() {
        if (activeMenuInstanceId !== null) {
            activeMenuInstanceId = null;
            renderInstances();
        }
    }

    function toggleInstanceMenu(id) {
        activeMenuInstanceId = activeMenuInstanceId === id ? null : id;
        renderInstances();
    }

    function openDiscordChannelModal(id) {
        const instance = instances.find((candidate) => candidate.id === id);
        if (!instance || instance.discordChannelId) {
            return;
        }

        pendingDiscordChannelInstanceId = id;
        discordChannelModalSubtitle.textContent = `Instance: ${id}`;
        discordChannelIdInput.value = '';
        discordChannelModalFeedback.hidden = true;
        discordChannelModalFeedback.textContent = '';
        discordChannelModalFeedback.className = 'config-feedback';
        activeMenuInstanceId = null;
        renderInstances();
        discordChannelModal.hidden = false;
        discordChannelIdInput.focus();
    }

    function closeDiscordChannelModal() {
        pendingDiscordChannelInstanceId = null;
        discordChannelForm.reset();
        discordChannelModalSubtitle.textContent = '';
        discordChannelModalFeedback.hidden = true;
        discordChannelModalFeedback.textContent = '';
        discordChannelModalFeedback.className = 'config-feedback';
        saveDiscordChannelBtn.disabled = false;
        saveDiscordChannelBtn.textContent = 'Save channel';
        discordChannelModal.hidden = true;
    }

    async function submitDiscordChannel(event) {
        event.preventDefault();
        if (!pendingDiscordChannelInstanceId) {
            return;
        }

        saveDiscordChannelBtn.disabled = true;
        saveDiscordChannelBtn.textContent = 'Saving...';
        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(pendingDiscordChannelInstanceId)}/discord/channel`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ channelId: discordChannelIdInput.value.trim() })
            });
            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || `HTTP ${response.status}: ${response.statusText}`);
            }

            term.write(`✓ ${data.message}\r\n`);
            closeDiscordChannelModal();
            await loadInstances();
        } catch (error) {
            discordChannelModalFeedback.hidden = false;
            discordChannelModalFeedback.textContent = error.message;
            discordChannelModalFeedback.className = 'config-feedback is-error';
            saveDiscordChannelBtn.disabled = false;
            saveDiscordChannelBtn.textContent = 'Save channel';
        }
    }

    async function clearDiscordChannel(id) {
        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}/discord/channel`, {
                method: 'DELETE'
            });
            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || `HTTP ${response.status}: ${response.statusText}`);
            }

            term.write(`✓ ${data.message}\r\n`);
            activeMenuInstanceId = null;
            await loadInstances();
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
        }
    }

    async function deleteInstance(id) {
        const confirmed = window.confirm('Are you sure you want to delete this instance?');
        if (!confirmed) {
            return;
        }

        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}`, { method: 'DELETE' });

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const data = await response.json();
            term.write(`✓ ${data.message}\r\n`);
            if (selectedInstance === id) {
                selectedInstance = null;
            }
            activeMenuInstanceId = null;
            await loadInstances();
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
        }
    }

    async function loadInstanceStatus(id) {
        try {
            const version = schedulerVersions.get(id);
            const stopVersion = stopVersions.get(id);
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}/status`);
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const status = await response.json();
            instances = sortInstances(instances.map((inst) => {
                if (inst.id !== id) return inst;
                let update = {
                    running: status.running,
                    state: status.state,
                    pid: status.pid,
                    statusMessage: status.statusMessage,
                    serverStatus: status.serverStatus,
                    autoStart: (schedulerStates.get(id) && schedulerStates.get(id).saving)
                        || schedulerVersions.get(id) !== version ? inst.autoStart : status['auto-start'],
                    properties: status.properties
                };
                if (stopVersions.get(id) !== stopVersion) {
                    update = preserveLifecycle(inst, update);
                } else {
                    observeRestartState(id, status.state);
                }
                return { ...inst, ...update };
            }));
            renderInstances();
            renderInstanceDetails();
        } catch (error) {
            term.write(`\r\n✗ Failed to load status: ${error.message}\r\n`);
        }
    }

    window.startInstanceWithoutProperties = async function(id) {
        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}/start-without-properties`, { method: 'POST' });
            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || `HTTP ${response.status}`);
            }
            term.write(`✓ ${data.message}\r\n`);
            await loadInstances();
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
        }
    };

    window.startInstance = async function(id) {
        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}/start`, { method: 'POST' });
            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || `HTTP ${response.status}`);
            }
            term.write(`✓ ${data.message}\r\n`);
            await loadInstances();
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
        }
    };

    window.stopInstance = async function(id) {
        if (stoppingRequests.has(id)) return;
        stoppingRequests.add(id);
        stopVersions.set(id, (stopVersions.get(id) || 0) + 1);
        renderInstances();
        renderInstanceDetails();
        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}/stop`, { method: 'POST' });
            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || `HTTP ${response.status}`);
            }
            instances = instances.map((inst) => inst.id === id
                ? { ...inst, state: 'stopped', running: false, pid: null, statusMessage: null, serverStatus: null }
                : inst);
            term.write(`✓ ${data.message}\r\n`);
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
            window.alert(`Failed to stop instance: ${error.message}`);
        } finally {
            stopVersions.set(id, (stopVersions.get(id) || 0) + 1);
            await loadInstances();
            stoppingRequests.delete(id);
            renderInstances();
            renderInstanceDetails();
        }
    };

    window.restartInstance = async function(id) {
        if (restartRequests.has(id) || stoppingRequests.has(id)) return;
        const restart = { starting: false };
        restartRequests.set(id, restart);
        stopVersions.set(id, (stopVersions.get(id) || 0) + 1);
        renderInstances();
        renderInstanceDetails();
        let timer;
        const poll = async () => {
            await loadInstanceStatus(id);
            if (restartRequests.get(id) === restart) {
                timer = setTimeout(poll, 500);
            }
        };
        timer = setTimeout(poll, 250);
        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(id)}/restart`, { method: 'POST' });
            const data = await response.json();
            if (!response.ok) {
                throw new Error(data.message || `HTTP ${response.status}`);
            }
            term.write(`✓ ${data.message}\r\n`);
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
            window.alert(`Failed to restart instance: ${error.message}`);
        } finally {
            clearTimeout(timer);
            stopVersions.set(id, (stopVersions.get(id) || 0) + 1);
            restartRequests.delete(id);
            await loadInstances();
            renderInstances();
            renderInstanceDetails();
            const version = stopVersions.get(id);
            const followStartup = async () => {
                if (stopVersions.get(id) !== version) return;
                const instance = instances.find((item) => item.id === id);
                if (!instance || instance.state !== 'starting') return;
                await loadInstanceStatus(id);
                if (stopVersions.get(id) === version) {
                    setTimeout(followStartup, 1000);
                }
            };
            setTimeout(followStartup, 1000);
        }
    };

    function toggleCreateForm() {
        const isHidden = createSection.hasAttribute('hidden');
        if (isHidden) {
            createSection.removeAttribute('hidden');
            createToggleBtn.setAttribute('aria-expanded', 'true');
            createToggleBtn.classList.add('is-active');
            createToggleBtn.title = 'Hide create form';
            document.getElementById('newInstanceServer').focus();
            return;
        }

        createSection.setAttribute('hidden', '');
        createToggleBtn.setAttribute('aria-expanded', 'false');
        createToggleBtn.classList.remove('is-active');
        createToggleBtn.title = 'Create new instance';
    }

    function updateDatabaseNameField() {
        const checkbox = document.getElementById('newInstanceUseDatabaseCheckbox');
        const wrapper = document.getElementById('newInstanceDatabaseNameWrapper');
        const input = document.getElementById('newInstanceDatabaseName');
        const server = document.getElementById('newInstanceServer').value.trim();
        const login = document.getElementById('newInstanceLogin').value.trim();

        if (checkbox.checked) {
            wrapper.style.display = 'block';
            if (!input.value && server && login) {
                input.value = `${server}#${login}`;
            }
            input.focus();
        } else {
            wrapper.style.display = 'none';
            input.value = '';
        }
    }

    async function createInstance(event) {
        if (event) {
            event.preventDefault();
        }

        const serverInput = document.getElementById('newInstanceServer');
        const loginInput = document.getElementById('newInstanceLogin');
        const databaseCheckbox = document.getElementById('newInstanceUseDatabaseCheckbox');
        const databaseNameInput = document.getElementById('newInstanceDatabaseName');
        const templateName = startTemplateSelect.value;

        const server = serverInput.value.trim();
        const login = loginInput.value.trim();

        if (!server) {
            term.write('✗ Server cannot be empty\r\n');
            return;
        }

        if (!login) {
            term.write('✗ Login cannot be empty\r\n');
            return;
        }

        if (!templateName) {
            term.write('✗ Please select a start template\r\n');
            return;
        }

        const databaseName = databaseCheckbox.checked ? databaseNameInput.value.trim() : null;

        try {
            const response = await fetch('/api/instances', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    server: server,
                    login: login,
                    templateName: templateName,
                    databaseName: databaseName
                })
            });

            if (response.status === 409) {
                term.write(`✗ Instance ${server}#${login} already exists\r\n`);
                return;
            }

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const data = await response.json();
            term.write(`✓ ${data.message}\r\n`);

            if (data.placeholders && data.placeholders.length) {
                openPlaceholderModal(data.id, data.placeholders, templateName, {
                    login: login,
                    server_name: server
                }, {
                    server: server,
                    login: login,
                    templateName: templateName,
                    databaseName: databaseName
                });
            } else {
                serverInput.value = '';
                loginInput.value = '';
                databaseCheckbox.checked = false;
                updateDatabaseNameField();
                await loadInstances();
            }
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
        }
    }

    async function submitPlaceholderValues(event) {
        event.preventDefault();

        if (!pendingInstanceCreation) {
            closePlaceholderModal();
            return;
        }

        const values = {};
        placeholderFields.querySelectorAll('input[data-placeholder-name]').forEach((input) => {
            values[input.dataset.placeholderName] = input.value;
        });

        try {
            const response = await fetch(`/api/instances/${encodeURIComponent(pendingInstanceCreation.instanceId)}/placeholders`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    ...pendingInstanceCreation.creationData,
                    placeholders: values
                })
            });

            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const data = await response.json();
            term.write(`✓ ${data.message}\r\n`);
            document.getElementById('newInstanceServer').value = '';
            document.getElementById('newInstanceLogin').value = '';
            document.getElementById('newInstanceUseDatabaseCheckbox').checked = false;
            document.getElementById('newInstanceDatabaseName').value = '';
            closePlaceholderModal();
            await loadInstances();
        } catch (error) {
            term.write(`✗ Error: ${error.message}\r\n`);
        }
    }

    document.getElementById('createInstanceForm').addEventListener('submit', createInstance);
    document.getElementById('createToggleBtn').addEventListener('click', toggleCreateForm);
    document.getElementById('placeholderForm').addEventListener('submit', submitPlaceholderValues);
    document.getElementById('cancelPlaceholderBtn').addEventListener('click', closePlaceholderModal);
    discordChannelForm.addEventListener('submit', submitDiscordChannel);
    document.getElementById('cancelDiscordChannelBtn').addEventListener('click', closeDiscordChannelModal);
    document.getElementById('refreshBtn').addEventListener('click', loadInstances);
    document.getElementById('globalSettingsBtn').addEventListener('click', openGlobalSettings);
    document.getElementById('cancelGlobalSettingsBtn').addEventListener('click', closeGlobalSettings);
    globalSettingsForm.addEventListener('submit', saveGlobalSettings);
    configThreadForm.addEventListener('submit', saveThreadConfigs);
    document.getElementById('cancelConfigThreadBtn').addEventListener('click', closeConfigThreadModal);
    addConfigForm.addEventListener('submit', (event) => {
        event.preventDefault();
        submitAddConfig();
    });
    document.getElementById('cancelAddConfigBtn').addEventListener('click', closeAddConfigModal);
    addConfigModal.addEventListener('click', (event) => {
        if (event.target === addConfigModal) {
            closeAddConfigModal();
        }
    });

    const dbCheckbox = document.getElementById('newInstanceUseDatabaseCheckbox');
    if (dbCheckbox) {
        dbCheckbox.addEventListener('change', updateDatabaseNameField);
    }

    const serverInput = document.getElementById('newInstanceServer');
    if (serverInput) {
        serverInput.addEventListener('input', updateDatabaseNameField);
    }

    const loginInput = document.getElementById('newInstanceLogin');
    if (loginInput) {
        loginInput.addEventListener('input', updateDatabaseNameField);
    }

    configThreadSelect.addEventListener('change', () => {
        configState.modalThread = configThreadSelect.value;
        configState.modalError = '';
        renderConfigThreadModal();
    });

    configThreadName.addEventListener('input', () => {
        configState.modalThreadName = configThreadName.value;
        configState.modalError = '';
        renderConfigThreadModal();
    });

    configThreadExistingModule.addEventListener('change', () => {
        configState.modalExistingModule = configThreadExistingModule.value;
    });

    configThreadNewModule.addEventListener('input', () => {
        configState.modalNewModule = configThreadNewModule.value;
    });

    configThreadDefinitionFields.addEventListener('input', (e) => {
        const input = e.target.closest('[data-thread-config-key]');
        if (!input) {
            return;
        }

        configState.modalValues[input.dataset.threadConfigKey] = input.value;
    });

    instancesList.addEventListener('click', (e) => {
        const menuButton = e.target.closest('.instance-menu-btn');
        if (menuButton) {
            e.stopPropagation();
            toggleInstanceMenu(menuButton.dataset.id);
            return;
        }

        const menuAction = e.target.closest('.instance-menu-action');
        if (menuAction) {
            e.stopPropagation();
            const { action, id } = menuAction.dataset;
            if (action === 'set-discord-channel') {
                openDiscordChannelModal(id);
            } else if (action === 'clear-discord-channel') {
                clearDiscordChannel(id);
            } else if (action === 'delete') {
                deleteInstance(id);
            }
            return;
        }

        const item = e.target.closest('.instance-item');
        if (item) {
            selectedInstance = item.dataset.id;
            syncConfigStateSelection();
            renderInstances();
            renderInstanceDetails();
            loadInstanceStatus(item.dataset.id);
            if (activeDetailsTab === 'configs') {
                loadConfigs(true);
            }
            if (activeDetailsTab === 'commands') {
                loadCommands(item.dataset.id);
            }
            if (activeDetailsTab === 'expressions') {
                loadExpressionCache(item.dataset.id);
            }
            if (activeDetailsTab === 'cache-entries') {
                loadCacheEntries(item.dataset.id);
            }
        }
    });

    instanceDetails.addEventListener('click', (e) => {
        const managedThreadsAction = e.target.closest('[data-managed-threads-action]');
        if (managedThreadsAction && selectedInstance) {
            loadManagedThreads(selectedInstance);
            return;
        }

        const tabButton = e.target.closest('[data-detail-tab]');
        if (tabButton) {
            activeDetailsTab = tabButton.dataset.detailTab;
            renderInstanceDetails();
            if (activeDetailsTab === 'configs') {
                loadConfigs(true);
            }
            if (activeDetailsTab === 'coordinates' && selectedInstance) {
                loadCoordinates(selectedInstance);
            }
            if (activeDetailsTab === 'commands' && selectedInstance) {
                loadCommands(selectedInstance);
            }
            if (activeDetailsTab === 'expressions' && selectedInstance) {
                loadExpressionCache(selectedInstance);
            }
            if (activeDetailsTab === 'cache-entries' && selectedInstance) {
                loadCacheEntries(selectedInstance);
            }
            return;
        }

        const expressionAction = e.target.closest('[data-expression-action]');
        if (expressionAction && selectedInstance) {
            evaluateExpression(selectedInstance);
            return;
        }
        const cacheEntryAction = e.target.closest('[data-cache-entry-action]');
        if (cacheEntryAction && selectedInstance) {
            putCacheEntry(selectedInstance);
            return;
        }
        const propertiesAction = e.target.closest('[data-properties-action]');
        if (propertiesAction) {
            if (propertiesAction.dataset.propertiesAction === 'choose') {
                instanceDetails.querySelector('[data-properties-file]')?.click();
            } else if (propertiesAction.dataset.propertiesAction === 'import') {
                importProperties();
            }
            return;
        }
        const configAction = e.target.closest('[data-config-action]');
        const coordinatesAction = e.target.closest('[data-coordinates-action]');
        const commandAction = e.target.closest('[data-command-action]');
        if (coordinatesAction) {
            loadCoordinates(selectedInstance);
            return;
        }
        if (commandAction) {
            if (commandAction.dataset.commandAction === 'reload') {
                if (selectedInstance) {
                    loadCommands(selectedInstance);
                }
            } else if (commandAction.dataset.commandAction === 'submit') {
                submitCommandRecipe();
            }
            return;
        }
        if (configAction) {
            const action = configAction.dataset.configAction;
            if (action === 'toggle-module') {
                const moduleName = configAction.dataset.moduleName;
                const content = configAction.closest('.config-module-card')?.querySelector('.config-thread-list');
                if (content) {
                    content.hidden = !content.hidden;
                    configAction.setAttribute('aria-expanded', String(!content.hidden));
                    configAction.setAttribute('aria-label', `${content.hidden ? 'Expand' : 'Collapse'} module ${moduleName}`);
                    const key = getConfigModuleExpansionKey(moduleName);
                    if (content.hidden) {
                        expandedConfigModules.delete(key);
                    } else {
                        expandedConfigModules.add(key);
                    }
                }
            } else if (action === 'toggle-thread') {
                const moduleName = configAction.dataset.moduleName;
                const threadName = configAction.dataset.threadName;
                const content = configAction.closest('.config-thread-card')?.querySelector('.config-thread-body');
                if (content) {
                    content.hidden = !content.hidden;
                    configAction.setAttribute('aria-expanded', String(!content.hidden));
                    configAction.setAttribute('aria-label', `${content.hidden ? 'Expand' : 'Collapse'} thread ${threadName}`);
                    const key = getConfigThreadExpansionKey(moduleName, threadName);
                    if (content.hidden) {
                        expandedConfigThreads.delete(key);
                    } else {
                        expandedConfigThreads.add(key);
                    }
                }
            } else if (action === 'open-add-config') {
                openAddConfigModal(configAction.dataset.moduleName, configAction.dataset.threadName);
            } else if (action === 'refresh') {
                loadConfigs(true);
            } else if (action === 'export') {
                exportConfigs();
            } else if (action === 'add-thread') {
                openAddThreadModal();
            } else if (action === 'open-config-modal') {
                const rowKey = configAction.dataset.rowKey;
                const config = findConfigByRowKey(rowKey);
                if (config) {
                    const currentValue = Object.prototype.hasOwnProperty.call(configState.dirtyValues, rowKey)
                        ? configState.dirtyValues[rowKey]
                        : (config.value ?? '');
                    window.ConfigModalRegistry.open(config.type, {
                        key: config.key,
                        value: currentValue,
                        type: config.type,
                        typeLabel: getConfigTypeLabel(config.type),
                        instanceId: selectedInstance || configState.instanceId,
                        onConfirm: (newValue) => {
                            const input = instanceDetails.querySelector(`[data-config-input="${CSS.escape(rowKey)}"]`);
                            if (input) {
                                input.value = newValue;
                            }
                            if (String(newValue) === String(config.value ?? '')) {
                                delete configState.dirtyValues[rowKey];
                            } else {
                                configState.dirtyValues[rowKey] = newValue;
                            }
                            delete configState.rowErrors[rowKey];
                            const saveButton = instanceDetails.querySelector(`[data-config-action="save-row"][data-row-key="${CSS.escape(rowKey)}"]`);
                            if (saveButton) {
                                saveButton.disabled = !Object.prototype.hasOwnProperty.call(configState.dirtyValues, rowKey);
                            }
                        }
                    });
                }
            } else if (action === 'save-row') {
                saveConfigRow(configAction.dataset.rowKey);
            } else if (action === 'delete-row') {
                deleteConfigRow(configAction.dataset.rowKey);
            } else if (action === 'change-thread-module') {
                changeThreadModule(configAction.dataset.moduleName, configAction.dataset.threadName);
            } else if (action === 'delete-thread') {
                deleteThread(configAction.dataset.moduleName, configAction.dataset.threadName);
            } else if (action === 'delete-module') {
                deleteModule(configAction.dataset.moduleName);
            }
            return;
        }
    });

    instanceDetails.addEventListener('change', (e) => {
        const propertiesFileInput = e.target.closest('[data-properties-file]');
        if (propertiesFileInput) {
            const inst = getSelectedInstance();
            if (inst) {
                getPropertiesImportState(inst.id).file = propertiesFileInput.files?.[0] || null;
                renderInstanceDetails();
            }
            return;
        }
        const select = e.target.closest('[data-command-select]');
        if (!select) {
            return;
        }
        const inst = getSelectedInstance();
        if (!inst) {
            return;
        }
        const state = commandsState.get(inst.id) || { status: 'idle', commands: [], selected: '', values: {} };
        state.selected = select.value;
        state.error = '';
        state.result = '';
        commandsState.set(inst.id, state);
        renderInstanceDetails();
    });

    instanceDetails.addEventListener('input', (e) => {
        const cacheEntryField = e.target.closest('[data-cache-entry-field]');
        if (cacheEntryField && selectedInstance) {
            getCacheEntriesState(selectedInstance)[cacheEntryField.dataset.cacheEntryField] = cacheEntryField.value;
            return;
        }
        const expressionField = e.target.closest('[data-expression-field]');
        if (expressionField && selectedInstance) {
            getExpressionsState(selectedInstance)[expressionField.dataset.expressionField] = expressionField.value;
            return;
        }
        const commandField = e.target.closest('[data-command-field]');
        if (commandField) {
            const inst = getSelectedInstance();
            if (!inst) {
                return;
            }
            const [commandName, fieldName] = String(commandField.dataset.commandField).split(':');
            const state = commandsState.get(inst.id) || { status: 'idle', commands: [], selected: '', values: {} };
            if (!state.values[commandName]) {
                state.values[commandName] = {};
            }
            state.values[commandName][fieldName] = commandField.value;
            commandsState.set(inst.id, state);
            return;
        }

        const input = e.target.closest('[data-config-input]');
        if (!input) {
            return;
        }

        const rowKey = input.dataset.configInput;
        const config = findConfigByRowKey(rowKey);
        if (!config) {
            return;
        }

        if (String(input.value) === String(config.value ?? '')) {
            delete configState.dirtyValues[rowKey];
        } else {
            configState.dirtyValues[rowKey] = input.value;
        }

        delete configState.rowErrors[rowKey];
        const saveButton = instanceDetails.querySelector(`[data-config-action="save-row"][data-row-key="${CSS.escape(rowKey)}"]`);
        if (saveButton) {
            saveButton.disabled = !Object.prototype.hasOwnProperty.call(configState.dirtyValues, rowKey);
        }
    });

    document.addEventListener('click', (e) => {
        if (!e.target.closest('.instance-menu-wrapper')) {
            closeInstanceMenu();
        }
    });

    loadStartTemplates();
    loadInstances();
    setInterval(loadInstances, 30000);
}

document.addEventListener('DOMContentLoaded', initApp);
