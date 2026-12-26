package org.enoch.conductor.api;

import org.enoch.common.command.CommandCatalogResponse;
import org.enoch.common.command.CommandSubmitRequest;
import org.enoch.common.command.CommandSubmitResponse;
import org.enoch.conductor.command.CommandRequestService;
import org.enoch.conductor.config.DeleteInstanceConfigsRequest;
import org.enoch.conductor.config.ConfigDefinitionsResponse;
import org.enoch.conductor.config.InstanceConfigResponse;
import org.enoch.conductor.config.InstanceConfigService;
import org.enoch.conductor.config.InstanceThreadConfigurationService;
import org.enoch.conductor.config.InstanceThreadConfigurationsResponse;
import org.enoch.conductor.config.UpdateInstanceConfigsRequest;
import org.enoch.conductor.instance.InstanceProfile;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.process.ProcessService;
import org.enoch.conductor.settings.ConductorSettings;
import org.enoch.conductor.startproperties.StartPropertiesRepository;
import org.enoch.conductor.startproperties.StartPropertyTemplate;
import org.enoch.common.status.StatusDetails;
import org.enoch.common.config.ConfigFiles;
import org.enoch.common.config.ConfigEntry;
import org.enoch.common.time.Time;
import org.enoch.conductor.discord.DiscordBotService;
import org.enoch.conductor.discord.DiscordStatusNotifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/instances")
@CrossOrigin(origins = "*")
public class InstanceController {

    private final ProcessService processService;
    private final ProfileRepository profileRepository;
    private final StartPropertiesRepository startPropertiesRepository;
    private final InstanceConfigService instanceConfigService;
    private final InstanceThreadConfigurationService instanceThreadConfigurationService;
    private final CommandRequestService commandRequestService;
    private final ConductorSettings conductorSettings;
    private final ObjectProvider<DiscordBotService> discordBotServiceProvider;
    private final ObjectProvider<DiscordStatusNotifier> discordStatusNotifierProvider;

    public InstanceController(ProcessService processService,
                              ProfileRepository profileRepository,
                              StartPropertiesRepository startPropertiesRepository,
                              InstanceConfigService instanceConfigService,
                              InstanceThreadConfigurationService instanceThreadConfigurationService,
                              CommandRequestService commandRequestService,
                              ConductorSettings conductorSettings,
                              ObjectProvider<DiscordBotService> discordBotServiceProvider,
                              ObjectProvider<DiscordStatusNotifier> discordStatusNotifierProvider) {
        this.processService = processService;
        this.profileRepository = profileRepository;
        this.startPropertiesRepository = startPropertiesRepository;
        this.instanceConfigService = instanceConfigService;
        this.instanceThreadConfigurationService = instanceThreadConfigurationService;
        this.commandRequestService = commandRequestService;
        this.conductorSettings = conductorSettings;
        this.discordBotServiceProvider = discordBotServiceProvider;
        this.discordStatusNotifierProvider = discordStatusNotifierProvider;
    }

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listInstances() throws Exception {
        List<InstanceProfile> profiles = profileRepository.loadAll();

        List<Map<String, Object>> response = profiles.stream()
                .map(profile -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("id", profile.getId());
                    item.put("auto-start", profile.getAutoStart());
                    item.put("databaseName", profile.getDatabaseName());
                    item.put("properties", profile.getProperties());
                    item.put("discordChannelId", profile.getDiscordChannelId());
                    boolean running = processService.isRunning(profile.getId());
                    item.put("running", running);
                    item.put("state", processService.getState(profile.getId()));
                    var runtime = processService.getRuntime(profile.getId());
                    item.put("pid", runtime != null ? runtime.getPid() : null);
                    item.put("serverStatus", processService.getLastServerStatus(profile.getId()));
                    return item;
                })
                .toList();

        return ResponseEntity.ok(response);
    }

    @GetMapping("/settings")
    public ResponseEntity<Map<String, Object>> getSettings() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("browserAutoOpen", conductorSettings.isBrowserAutoOpen());
        settings.put("webSocketDebug", conductorSettings.isWebSocketDebug());
        settings.put("instancesDir", conductorSettings.getInstancesDir());
        settings.put("startPropertiesDir", conductorSettings.getStartPropertiesDir());
        settings.put("templatesDir", conductorSettings.getTemplatesDir());
        settings.put("workerJar", conductorSettings.getWorkerJar());
        settings.put("autoStartIntervalMs", conductorSettings.getInstanceMonitorIntervalMs());
        settings.put("workerDisconnectTimeoutMs", conductorSettings.getWorkerDisconnectTimeoutMs());
        settings.put("serverPort", conductorSettings.getServerPort());
        settings.put("discordBotToken", conductorSettings.getDiscordBotToken());
        return ResponseEntity.ok(settings);
    }

    @PostMapping("/settings")
    public ResponseEntity<Map<String, Object>> saveSettings(@RequestBody Map<String, Object> request) throws IOException {
        ConductorSettings next = conductorSettings.copy();
        Object browserAutoOpen = request.get("browserAutoOpen");
        if (browserAutoOpen != null) {
            next.setBrowserAutoOpen(Boolean.parseBoolean(String.valueOf(browserAutoOpen)));
        }
        Object webSocketDebug = request.get("webSocketDebug");
        if (webSocketDebug != null) {
            next.setWebSocketDebug(Boolean.parseBoolean(String.valueOf(webSocketDebug)));
        }
        Object instancesDir = request.get("instancesDir");
        if (instancesDir != null && String.valueOf(instancesDir).isBlank() == false) {
            next.setInstancesDir(String.valueOf(instancesDir).trim());
        }
        Object startPropertiesDir = request.get("startPropertiesDir");
        if (startPropertiesDir != null && String.valueOf(startPropertiesDir).isBlank() == false) {
            next.setStartPropertiesDir(String.valueOf(startPropertiesDir).trim());
        }
        Object templatesDir = request.get("templatesDir");
        if (templatesDir != null && String.valueOf(templatesDir).isBlank() == false) {
            next.setTemplatesDir(String.valueOf(templatesDir).trim());
        }
        Object workerJar = request.get("workerJar");
        if (workerJar != null) {
            next.setWorkerJar(String.valueOf(workerJar).trim());
        }
        Object interval = request.get("autoStartIntervalMs");
        if (interval != null) {
            next.setInstanceMonitorIntervalMs(Long.parseLong(String.valueOf(interval).trim()));
        }
        Object timeout = request.get("workerDisconnectTimeoutMs");
        if (timeout != null) {
            next.setWorkerDisconnectTimeoutMs(Long.parseLong(String.valueOf(timeout).trim()));
        }
        Object serverPort = request.get("serverPort");
        if (serverPort != null) {
            next.setServerPort(Integer.parseInt(String.valueOf(serverPort).trim()));
        }
        Object discordBotToken = request.get("discordBotToken");
        if (discordBotToken != null) {
            next.setDiscordBotToken(String.valueOf(discordBotToken).trim());
        }

        conductorSettings.apply(next);
        refreshDiscordBot();
        Map<String, Object> saved = new HashMap<>();
        saved.put("message", "Settings saved");
        saved.put("browserAutoOpen", conductorSettings.isBrowserAutoOpen());
        saved.put("webSocketDebug", conductorSettings.isWebSocketDebug());
        saved.put("instancesDir", conductorSettings.getInstancesDir());
        saved.put("startPropertiesDir", conductorSettings.getStartPropertiesDir());
        saved.put("templatesDir", conductorSettings.getTemplatesDir());
        saved.put("workerJar", conductorSettings.getWorkerJar());
        saved.put("autoStartIntervalMs", conductorSettings.getInstanceMonitorIntervalMs());
        saved.put("workerDisconnectTimeoutMs", conductorSettings.getWorkerDisconnectTimeoutMs());
        saved.put("serverPort", conductorSettings.getServerPort());
        saved.put("discordBotToken", conductorSettings.getDiscordBotToken());
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/templates")
    public ResponseEntity<List<StartPropertyTemplate>> listTemplates() throws Exception {
        return ResponseEntity.ok(startPropertiesRepository.listTemplates());
    }

    @PostMapping("/{id}/start")
    public ResponseEntity<Map<String, String>> startInstance(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.loadAll().stream()
                .filter(p -> p.getId().equals(id))
                .findFirst()
                .orElse(null);
        
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }
        
        try {
            processService.start(profile);
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", e.getMessage(),
                    "id", id
            ));
        }
        return ResponseEntity.ok(Map.of("message", "Instance started", "id", id));
    }

    @PostMapping("/{id}/start-without-properties")
    public ResponseEntity<Map<String, String>> startInstanceWithoutProperties(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.loadAll().stream()
                .filter(p -> p.getId().equals(id))
                .findFirst()
                .orElse(null);

        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            processService.startWithoutProperties(profile);
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", e.getMessage(),
                    "id", id
            ));
        }
        return ResponseEntity.ok(Map.of("message", "Instance started without properties", "id", id));
    }

    @PostMapping("/{id}/stop")
    public ResponseEntity<Map<String, String>> stopInstance(@PathVariable String id) {
        processService.stop(id);
        return ResponseEntity.ok(Map.of("message", "Instance stopped", "id", id));
    }

    @PostMapping("/{id}/restart")
    public ResponseEntity<Map<String, String>> restartInstance(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.loadAll().stream()
                .filter(p -> p.getId().equals(id))
                .findFirst()
                .orElse(null);
        
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }
        
        try {
            processService.restart(profile);
        } catch (IOException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", e.getMessage(),
                    "id", id
            ));
        }
        return ResponseEntity.ok(Map.of("message", "Instance restarted", "id", id));
    }

    @GetMapping("/{id}/status")
    public ResponseEntity<Map<String, Object>> getInstanceStatus(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.loadAll().stream()
                .filter(p -> p.getId().equals(id))
                .findFirst()
                .orElse(null);
        
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }
        
        Map<String, Object> status = new HashMap<>();
        status.put("id", profile.getId());
        boolean running = processService.isRunning(id);
        status.put("running", running);
        status.put("state", processService.getState(id));
        status.put("auto-start", profile.getAutoStart());
        status.put("databaseName", profile.getDatabaseName());
        status.put("properties", profile.getProperties());
        status.put("discordChannelId", profile.getDiscordChannelId());
        var runtime = processService.getRuntime(id);
        status.put("pid", runtime != null ? runtime.getPid() : -1);

        if (running) {
            long previousUpdateAt = processService.getLastStatusUpdatedAt(id);
            boolean requestSent = false;
            try {
                requestSent = processService.requestStatus(id);
            } catch (Exception e) {
                System.err.println("Failed to request status for instance " + id + ": " + e.getMessage());
                status.put("statusMessage", "Status request failed: " + e.getMessage());
            }

            if (requestSent) {
                long deadline = System.currentTimeMillis() + 300;
                while (System.currentTimeMillis() < deadline
                        && processService.getLastStatusUpdatedAt(id) <= previousUpdateAt) {
                    try {
                        Thread.sleep(25);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                if (processService.getLastStatusUpdatedAt(id) <= previousUpdateAt) {
                    status.put("statusMessage", "Timed out waiting for a status response from the instance.");
                }
            } else {
                if (!status.containsKey("statusMessage")) {
                    status.put("statusMessage", "WebSocket is not connected; status is unavailable.");
                }
            }
        }

        if (!status.containsKey("statusMessage")) {
            status.put("statusMessage", processService.getLastStatusMessage(id));
        }
        status.put("webSocketConnected", processService.isWorkerConnected(id));
        status.put("state", processService.getState(id));
        status.put("statusUpdatedAt", processService.getLastStatusUpdatedAt(id));
        status.put("serverStatus", processService.getLastServerStatus(id));

        return ResponseEntity.ok(status);
    }

    @GetMapping("/{id}/status/colonies")
    public ResponseEntity<?> getInstanceStatusColonies(@PathVariable String id,
                                                       @RequestParam(defaultValue = "0") int offset,
                                                       @RequestParam(defaultValue = "25") int limit) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        if (offset < 0 || limit < 1 || limit > 25) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "offset must be non-negative and limit must be between 1 and 25"
            ));
        }
        try {
            StatusDetails details = processService.requestStatusDetails(id, offset, limit);
            return ResponseEntity.ok(details);
        } catch (IllegalStateException e) {
            String message = e.getMessage() == null ? "Status details request failed" : e.getMessage();
            return ResponseEntity.status(message.startsWith("Timed out") ? 504 : 409)
                    .body(Map.of("error", message));
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                    "error", "Failed to fetch status details: " + e.getMessage()
            ));
        }
    }

    @GetMapping("/{id}/commands")
    public ResponseEntity<CommandCatalogResponse> getAvailableCommands(@PathVariable String id) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            return ResponseEntity.ok(commandRequestService.fetchCatalog(id));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(CommandCatalogResponse.builder().commands(List.of()).build());
        }
    }

    @PostMapping("/{id}/commands")
    public ResponseEntity<CommandSubmitResponse> submitCommand(@PathVariable String id,
                                                              @RequestBody CommandSubmitRequest request) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            return ResponseEntity.ok(commandRequestService.submitRecipe(id, request));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                    .body(CommandSubmitResponse.builder()
                            .commandName(request == null ? "" : request.getCommandName())
                            .generatedCount(0)
                            .queuedCount(0)
                            .message(e.getMessage())
                            .build());
        }
    }

    @PostMapping
    public ResponseEntity<CreateInstanceResponse> createInstance(@RequestBody CreateInstanceRequest request) throws Exception {
        String server = trimToNull(request.server());
        String login = trimToNull(request.login());
        String templateName = request.templateName();

        if (server == null || login == null) {
            return ResponseEntity.badRequest().build();
        }

        if (templateName == null || templateName.isBlank()) {
            return ResponseEntity.badRequest().build();
        }

        String instanceId = server + "#" + login;

        StartPropertyTemplate template;
        try {
            template = startPropertiesRepository.getTemplate(templateName);
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }

        if (template == null) {
            return ResponseEntity.badRequest().build();
        }

        if (profileRepository.findById(instanceId).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }

        List<String> placeholders = template.placeholders();
        if (placeholders.isEmpty()) {
            materializeInstance(instanceId, templateName, trimToNull(request.databaseName()), Map.of());
            return ResponseEntity.ok(new CreateInstanceResponse("Instance created", instanceId, placeholders));
        }

        return ResponseEntity.ok(new CreateInstanceResponse("Instance prepared", instanceId, placeholders));
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }

        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @PostMapping("/{id}/placeholders")
    public ResponseEntity<Map<String, String>> applyPlaceholders(@PathVariable String id,
                                                                 @RequestBody ApplyPlaceholdersRequest request) throws Exception {
        String server = trimToNull(request.server());
        String login = trimToNull(request.login());
        String templateName = request.templateName();

        if (server == null || login == null || templateName == null || templateName.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Missing instance metadata",
                    "id", id
            ));
        }

        String derivedId = server + "#" + login;
        if (!derivedId.equals(id)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Instance id mismatch",
                    "id", id
            ));
        }

        if (profileRepository.findById(id).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "message", "Instance already exists",
                    "id", id
            ));
        }

        if (request.placeholders() == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Missing placeholder values",
                    "id", id
            ));
        }

        try {
            materializeInstance(
                    id,
                    templateName,
                    trimToNull(request.databaseName()),
                    request.placeholders()
            );
            return ResponseEntity.ok(Map.of(
                    "message", "Instance created",
                    "id", id
            ));
        } catch (IOException | IllegalArgumentException e) {
            try {
                profileRepository.delete(id);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            return ResponseEntity.badRequest().body(Map.of(
                    "message", e.getMessage(),
                    "id", id
            ));
        }
    }

    private void materializeInstance(String id, String templateName, String databaseName, Map<String, String> placeholderValues) throws Exception {
        InstanceProfile profile = new InstanceProfile();
        profile.setId(id);
        profile.setDatabaseName(databaseName);

        try {
            Path instanceDir = profileRepository.resolveInstanceDir(id);
            startPropertiesRepository.copyTemplateToInstance(templateName, instanceDir);
            Path propertiesPath = instanceDir.resolve("server.properties");
            startPropertiesRepository.applyPlaceholderValues(propertiesPath, placeholderValues);
            profile.setProperties("server.properties");
            profileRepository.save(profile);
        } catch (Exception e) {
            try {
                profileRepository.delete(id);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
            }
            throw e;
        }
    }

    @PutMapping("/{id}/auto-start")
    public ResponseEntity<Map<String, Object>> updateAutoStart(@PathVariable String id,
                                                                 @RequestBody Map<String, String> request) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        String autoStart = request == null ? null : request.get("auto-start");
        if (!isValidAutoStartSchedule(autoStart)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Invalid auto-start schedule"));
        }
        profile.setAutoStart(autoStart);
        profileRepository.save(profile);
        processService.applyAutomaticSchedules();
        return ResponseEntity.ok(Map.of("id", id, "auto-start", autoStart));
    }

    private boolean isValidAutoStartSchedule(String autoStart) {
        if (autoStart == null || autoStart.isEmpty()) {
            return false;
        }
        String plan = autoStart.startsWith("off") ? autoStart.substring(3)
                : autoStart.startsWith("on") ? autoStart.substring(2) : autoStart;
        if (plan.isEmpty()) {
            return autoStart.equals("on") || autoStart.equals("off");
        }
        try {
            for (String interval : plan.split(";", -1)) {
                String[] endpoints = interval.split("-", -1);
                if (endpoints.length != 2) {
                    return false;
                }
                for (String endpoint : endpoints) {
                    String[] parts = endpoint.split("\\?", -1);
                    if (parts.length > 2 || parts[0].isEmpty()
                            || (parts.length == 2 && parts[1].isEmpty())) {
                        return false;
                    }
                    new Time(endpoint).getValue();
                }
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @PostMapping("/{id}/discord/channel")
    public ResponseEntity<Map<String, Object>> assignDiscordChannel(@PathVariable String id,
                                                                   @RequestBody Map<String, String> request) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        String channelId = request == null ? null : request.get("channelId");
        if (channelId == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Missing channelId",
                    "id", id
            ));
        }

        String normalized = channelId.trim();
        if (normalized.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Discord channel id cannot be empty",
                    "id", id
            ));
        }
        if (!org.enoch.conductor.discord.DiscordChannelValidator.isAllowedForNotification(normalized)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Discord channel id is invalid. Expected a numeric Discord channel id.",
                    "id", id
            ));
        }

        profile.setDiscordChannelId(normalized);
        profileRepository.save(profile);
        refreshDiscordBot();
        DiscordStatusNotifier notifier = discordStatusNotifierProvider.getIfAvailable();
        if (notifier != null) {
            notifier.resetLastNotifiedState(id);
            notifier.publishState(id, processService.getState(id));
        }
        return ResponseEntity.ok(Map.of(
                "message", "Discord channel assigned",
                "id", id,
                "discordChannelId", normalized
        ));
    }

    @DeleteMapping("/{id}/discord/channel")
    public ResponseEntity<Map<String, Object>> clearDiscordChannel(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        profile.setDiscordChannelId(null);
        profileRepository.save(profile);
        refreshDiscordBot();
        DiscordStatusNotifier notifier = discordStatusNotifierProvider.getIfAvailable();
        if (notifier != null) {
            notifier.resetLastNotifiedState(id);
        }
        Map<String, Object> response = new HashMap<>();
        response.put("message", "Discord channel cleared");
        response.put("id", id);
        response.put("discordChannelId", null);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}/discord/channel")
    public ResponseEntity<Map<String, Object>> getDiscordChannel(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        Map<String, Object> response = new HashMap<>();
        response.put("id", id);
        response.put("discordChannelId", profile.getDiscordChannelId());
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, String>> deleteInstance(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);

        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        if (processService.isRunning(id)) {
            processService.stop(id);
        }

        try {
            profileRepository.delete(id);
        } catch (IOException e) {
            throw e;
        }
        DiscordStatusNotifier notifier = discordStatusNotifierProvider.getIfAvailable();
        if (notifier != null) {
            notifier.resetLastNotifiedState(id);
        }
        refreshDiscordBot();

        return ResponseEntity.ok(Map.of(
                "message", "Instance deleted",
                "id", id
        ));
    }

    @GetMapping("/{id}/configs")
    public ResponseEntity<?> getInstanceConfigs(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            var configs = instanceConfigService.fetchConfigs(id);
            return ResponseEntity.ok(new InstanceConfigResponse(id, configs));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @GetMapping("/{id}/thread-configurations")
    public ResponseEntity<?> getManagedThreadConfigurations(@PathVariable String id) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        try {
            var definitions = instanceThreadConfigurationService.fetchManagedDefinitions(id);
            var modules = instanceThreadConfigurationService.getModules(id);
            var availableTypes = instanceThreadConfigurationService.getAvailableTypes(id);
            return ResponseEntity.ok(new InstanceThreadConfigurationsResponse(id, definitions, modules, availableTypes));
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? "Unknown thread configuration error" : e.getMessage();
            if (message.contains("timed out")) {
                return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(Map.of("error", message));
            }
            if (message.contains("offline") || message.contains("disconnected")) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", message));
        }
    }

    @GetMapping("/{id}/managed-threads")
    public ResponseEntity<?> getManagedThreads(@PathVariable String id) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            return ResponseEntity.ok(instanceThreadConfigurationService.fetchManagedThreads(id));
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? "Unknown managed thread error" : e.getMessage();
            if (message.contains("timed out")) {
                return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT).body(Map.of("error", message));
            }
            if (message.contains("offline") || message.contains("disconnected")) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", message));
            }
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", message));
        }
    }

    @GetMapping("/{id}/coordinate-functions")
    public ResponseEntity<?> getCoordinateFunctions(@PathVariable String id) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            var functions = instanceThreadConfigurationService.fetchCoordinateFunctions(id);
            return ResponseEntity.ok(Map.of("instanceId", id, "functions", functions));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @GetMapping("/{id}/configs/definitions")
    public ResponseEntity<?> getConfigDefinitions(@PathVariable String id) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            var definitions = instanceConfigService.fetchDefinitions(id);
            return ResponseEntity.ok(new ConfigDefinitionsResponse(id, definitions));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @PostMapping("/{id}/modules/config")
    public ResponseEntity<?> setModuleConfig(@PathVariable String id, @RequestBody ConfigEntry config) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        if (config == null || config.getModule() == null || config.getModule().isBlank()
                || config.getKey() == null || config.getKey().isBlank()
                || config.getValue() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Module, key, and value are required"));
        }
        try {
            instanceConfigService.setModuleEntry(id, config);
            var definitions = instanceThreadConfigurationService.fetchManagedDefinitions(id);
            var refreshedModules = instanceThreadConfigurationService.getModules(id);
            var availableTypes = instanceThreadConfigurationService.getAvailableTypes(id);
            return ResponseEntity.ok(new InstanceThreadConfigurationsResponse(id, definitions, refreshedModules, availableTypes));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @PostMapping("/{id}/configs/export")
    public ResponseEntity<?> exportInstanceConfigs(@PathVariable String id,
                                                   @RequestBody(required = false) Map<String, Object> request) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        String exportPath = request == null ? null
                : request.entrySet().stream()
                        .filter(entry -> "export-config".equals(entry.getKey()) || "exportPath".equals(entry.getKey()) || "path".equals(entry.getKey()))
                        .map(entry -> String.valueOf(entry.getValue()))
                        .findFirst()
                        .orElse(null);
        try {
            Map<String, Object> result = instanceConfigService.exportConfiguration(id, exportPath);
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @PostMapping("/{id}/configs")
    public ResponseEntity<?> setInstanceConfigs(@PathVariable String id, @RequestBody UpdateInstanceConfigsRequest request) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            var configs = instanceConfigService.setConfigs(id, request.configs() == null ? List.of() : request.configs());
            return ResponseEntity.ok(new InstanceConfigResponse(id, configs));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @PostMapping(value = "/{id}/configs/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importInstanceConfigs(@PathVariable String id,
                                                   @RequestPart(value = "file", required = false) MultipartFile file)
            throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        Path uploadedFile = null;
        try {
            Path source;
            if (file != null && !file.isEmpty()) {
                Path instanceDir = profileRepository.resolveInstanceDir(id).toAbsolutePath().normalize();
                uploadedFile = Files.createTempFile(instanceDir, ".config-import-", ".properties");
                file.transferTo(uploadedFile);
                List<ConfigEntry> configs = ConfigFiles.loadFromFile(uploadedFile.toString(), instanceDir);
                return applyImportedConfigs(id, configs);
            } else {
                source = profileRepository.resolvePropertiesPath(profile);
            }

            List<ConfigEntry> configs = ConfigFiles.loadFromFile(source.toString());
            return applyImportedConfigs(id, configs);
        } catch (IOException | IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error",
                    e.getMessage() == null ? "Unable to import configuration file" : e.getMessage()));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        } finally {
            if (uploadedFile != null) {
                Files.deleteIfExists(uploadedFile);
            }
        }
    }

    private ResponseEntity<?> applyImportedConfigs(String id, List<ConfigEntry> configs) throws Exception {
        if (configs.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No configuration entries found in the selected file"));
        }
        instanceConfigService.setConfigs(id, configs);
        return ResponseEntity.ok(Map.of("instanceId", id, "importedCount", configs.size()));
    }

    @PostMapping("/{id}/thread-module")
    public ResponseEntity<?> changeThreadModule(@PathVariable String id, @RequestBody Map<String, Object> request) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            Object configPayload = request.get("config");
            if (!(configPayload instanceof Map<?, ?> configMap)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Thread config is required"));
            }
            var config = new ConfigEntry(
                    configValue(configMap, "module"),
                    configValue(configMap, "thread"),
                    configValue(configMap, "key"),
                    configValue(configMap, "value"));
            String moduleName = request.get("module") instanceof String value ? value.trim() : "";
            if (moduleName.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Thread config and destination module are required"));
            }
            instanceConfigService.changeThreadModule(id, config, moduleName);
            return ResponseEntity.ok(Map.of("message", "Thread module changed"));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @DeleteMapping("/{id}/module")
    public ResponseEntity<?> deleteModule(@PathVariable String id, @RequestBody Map<String, Object> request) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            var config = new ConfigEntry(
                    configValue(request, "module"),
                    configValue(request, "thread"),
                    configValue(request, "key"),
                    configValue(request, "value"));
            instanceConfigService.deleteModule(id, config);
            return ResponseEntity.ok(Map.of("message", "Module deleted"));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @DeleteMapping("/{id}/thread")
    public ResponseEntity<?> deleteThread(@PathVariable String id, @RequestBody Map<String, Object> request) throws Exception {
        if (profileRepository.findById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        try {
            var config = new ConfigEntry(
                    configValue(request, "module"),
                    configValue(request, "thread"),
                    configValue(request, "key"),
                    configValue(request, "value"));
            instanceConfigService.deleteThread(id, config);
            return ResponseEntity.ok(Map.of("message", "Thread deleted"));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    @DeleteMapping("/{id}/configs")
    public ResponseEntity<?> deleteInstanceConfigs(@PathVariable String id, @RequestBody DeleteInstanceConfigsRequest request) throws Exception {
        InstanceProfile profile = profileRepository.findById(id).orElse(null);
        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        try {
            var configs = instanceConfigService.deleteConfigs(id, request.configs() == null ? List.of() : request.configs());
            return ResponseEntity.ok(new InstanceConfigResponse(id, configs));
        } catch (RuntimeException e) {
            return mapConfigException(e);
        }
    }

    private static String configValue(Map<?, ?> values, String key) {
        Object value = values.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private ResponseEntity<Map<String, String>> mapConfigException(RuntimeException e) {
        String message = e.getMessage() == null ? "Unknown config error" : e.getMessage();

        if (message.contains("timed out")) {
            return ResponseEntity.status(504).body(Map.of("error", message));
        }

        if (message.contains("offline") || message.contains("disconnected")) {
            return ResponseEntity.status(409).body(Map.of("error", message));
        }

        if (message.startsWith("Config request failed:")) {
            return ResponseEntity.badRequest().body(Map.of("error", message));
        }

        return ResponseEntity.status(409).body(Map.of("error", message));
    }

    private void refreshDiscordBot() {
        DiscordBotService discordBotService = discordBotServiceProvider.getIfAvailable();
        if (discordBotService != null) {
            discordBotService.refresh();
        }
    }
}
