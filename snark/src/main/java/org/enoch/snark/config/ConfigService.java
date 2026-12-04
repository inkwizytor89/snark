package org.enoch.snark.config;

import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.enoch.common.config.ConfigEntry;
import org.enoch.common.config.ConfigDefinition;
import org.enoch.common.config.ModuleDefinition;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.common.time.Duration;
import org.enoch.common.time.Schedule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.db.entity.ModuleEntity;
import org.enoch.snark.db.entity.ThreadEntity;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.db.repository.ModuleRepository;
import org.enoch.snark.db.repository.ThreadRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.time.LocalDateTime;
import static org.enoch.common.config.ConfigDefinition.COMMAND_LIMIT;
import static org.enoch.common.config.ConfigDefinition.CONDITIONS;
import static org.enoch.common.config.ConfigDefinition.PAUSE;
import static org.enoch.common.config.ConfigDefinition.TIME;
import static org.enoch.common.config.ConfigDefinition.TYPE;
import static org.enoch.common.config.ThreadDefinition.MAIN;

@Component
@RequiredArgsConstructor
@Slf4j
@Order(1)
public class ConfigService implements ApplicationRunner {

    private static final String GLOBAL_MODULE = "global";
    private static final String DEFAULT_MODULE_TIME = "on";
    private static final String DEFAULT_MODULE_CONDITIONS = "";
    public static final String TEMPLATE = "template";
    private static List<ConfigEntry> configs = new ArrayList<>();

    private final ModuleRepository moduleRepository;
    private final ThreadRepository threadRepository;
    private final ConfigRepository configRepository;

    @Value("${properties:}")
    private String propertiesPath;

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        if (StringUtils.isNotBlank(propertiesPath)) {
            loadFromFile(propertiesPath);
        }
        if (args != null && args.containsOption("export-config")) {
            List<String> exportPaths = args.getOptionValues("export-config");
            exportConfiguration(exportPaths == null || exportPaths.isEmpty() ? null : exportPaths.get(0));
        }
    }

    @Transactional
    public void updateThreads(List<ConfigEntry> configTerms) {
        if (configTerms == null) {
            return;
        }
        for (ConfigEntry term : configTerms) {
            if (term == null) {
                continue;
            }
            try {
                boolean typeUpdate = "type".equalsIgnoreCase(term.getKey());
                if (typeUpdate) {
                    term.setValue(ThreadType.resolveType(term.getValue()));
                }

                if (isModuleSetting(term)) {
                    updateModuleSetting(term);
                    continue;
                }

                ThreadEntity threadEntity = threadRepository.find(term.getModule(), term.getThread())
                        .orElseGet(() -> createThreadEntity(term));
                boolean isCustomConfig = !isControlConfigKey(term.getKey());

                if (isCustomConfig) {
                    ConfigEntity storedConfig = threadEntity.findConfig(term.getKey())
                            .orElseGet(() -> configRepository.findByThreadAndKey(threadEntity, term.getKey()).orElse(null));
                    if (storedConfig != null) {
                        storedConfig.value = term.getValue();
                        storedConfig.updated = LocalDateTime.now();
                        threadEntity.updated = LocalDateTime.now();
                        ConfigEntity savedConfig = configRepository.save(storedConfig);
                        threadRepository.save(threadEntity);
                        log.info("Updated config: module='{}', thread='{}', key='{}', value='{}', id={}.",
                                term.getModule(), term.getThread(), savedConfig.key, savedConfig.value, savedConfig.id);
                    } else {
                        ConfigEntity config = new ConfigEntity(threadEntity, term.getKey(), term.getValue());
                        if (config.key == null || config.key.isBlank() || config.value == null) {
                            throw new IllegalArgumentException("Cannot persist config with empty key or value");
                        }
                        threadEntity.updated = LocalDateTime.now();
                        ConfigEntity savedConfig = configRepository.save(config);
                        threadRepository.save(threadEntity);
                        log.info("Created config: module='{}', thread='{}', key='{}', value='{}', id={}.",
                                term.getModule(), term.getThread(), savedConfig.key, savedConfig.value, savedConfig.id);
                    }
                } else {
                    threadEntity.applyUnsavedConfigUpdate(term);
                    threadEntity.updated = LocalDateTime.now();
                    threadRepository.save(threadEntity);
                    log.info("Updated config: module='{}', thread='{}', key='{}', value='{}'.",
                            term.getModule(), term.getThread(), term.getKey(), term.getValue());
                }
            } catch (RuntimeException exception) {
                log.error("Failed to update config: module='{}', thread='{}', key='{}', value='{}'",
                        term.getModule(), term.getThread(), term.getKey(), term.getValue(), exception);
                throw exception;
            }
        }
    }

    private boolean isControlConfigKey(String key) {
        if (key == null) {
            return false;
        }
        return Stream.of(TIME, TYPE, PAUSE, COMMAND_LIMIT, CONDITIONS)
                .anyMatch(controlKey -> controlKey.equalsIgnoreCase(key));
    }

    @Transactional
    public void changeThreadModule(ConfigEntry term, String moduleName) {
        ThreadEntity thread = threadRepository.find(term.getModule(), term.getThread())
                .orElseThrow(() -> new RuntimeException(
                        "Could not find thread '" + term.getThread() + "' in module '" + term.getModule() + "'"));
        ModuleEntity module = moduleRepository.findByName(moduleName)
                .orElseGet(() -> moduleRepository.save(new ModuleEntity(moduleName)));

        module.updated = LocalDateTime.now();
        moduleRepository.save(module);

        moduleRepository.findByName(term.getModule()).ifPresent(sourceModule -> {
            sourceModule.updated = LocalDateTime.now();
            moduleRepository.save(sourceModule);
        });

        thread.module = module;
        thread.updated = LocalDateTime.now();
        threadRepository.save(thread);
    }

    @Transactional
    public void deleteModule(ConfigEntry term) {
        moduleRepository.findByName(term.getModule()).ifPresent(module -> {
            List<ThreadEntity> threads = threadRepository.findByModule(module);
            for (ThreadEntity thread : threads) {
                List<ConfigEntity> configs = configRepository.findByThread_Module_NameAndThread_Name(
                        term.getModule(), thread.name);
                configRepository.deleteAll(configs);
            }
            threadRepository.deleteAll(threads);
            moduleRepository.delete(module);
            log.info("Deleted module '{}' and all its threads and configurations", term.getModule());
        });
    }

    @Transactional(readOnly = true)
    public List<ModuleDefinition> listModuleDefinitions() {
        List<ModuleEntity> modules = moduleRepository.findAll();
        return (modules == null ? List.<ModuleEntity>of() : modules).stream()
                .map(this::buildModuleDefinition)
                .toList();
    }

    private ModuleDefinition buildModuleDefinition(ModuleEntity module) {
        ModuleDefinition definition = new ModuleDefinition(module.name, module.time, module.conditions, module.createdOn, module.updated);

        Map<String, ConfigDefinition> configs = new java.util.LinkedHashMap<>();
        configs.put(TIME, ConfigDefinition.time(module.time));
        configs.put(CONDITIONS, ConfigDefinition.conditions(module.conditions));

        threadRepository.findConfigsByModuleAndName(module, MAIN)
                .forEach(config -> configs.put(config.key, new ConfigDefinition(
                        config.key, config.value, configTypeForKey(config.key), false, "")));

        definition.setConfigs(new ArrayList<>(configs.values()));
        return definition;
    }

    @Transactional
    public ModuleDefinition updateModule(ConfigEntry term) {
        if (term == null || term.getModule() == null || term.getModule().isBlank()
                || term.getKey() == null || term.getKey().isBlank()) {
            throw new IllegalArgumentException("Module, key, and value are required");
        }

        ModuleEntity module = moduleRepository.findByName(term.getModule())
                .orElseGet(() -> moduleRepository.save(new ModuleEntity(term.getModule())));
        switch (term.getKey()) {
            case TIME -> module.time = term.getValue();
            case CONDITIONS -> module.conditions = term.getValue();
            default -> throw new IllegalArgumentException("Unsupported module configuration key: " + term.getKey());
        }
        module.updated = LocalDateTime.now();
        moduleRepository.save(module);

        ModuleDefinition definition = new ModuleDefinition(module.name, module.time, module.conditions, module.createdOn, module.updated);
        definition.setConfigs(List.of(ConfigDefinition.time(module.time), ConfigDefinition.conditions(module.conditions)));
        return definition;
    }

    @Transactional(readOnly = true)
    public List<ThreadDefinition> listThreadDefinitions() {
        List<ThreadDefinition> available = ThreadType.availableDefinitions();
        return threadRepository.findAllWithModule().stream()
                .filter(thread -> !"main".equals(thread.name))
                .map(thread -> buildThreadDefinition(thread, available))
                .sorted((left, right) -> {
                    int moduleComparison = String.valueOf(left.getModule()).compareTo(String.valueOf(right.getModule()));
                    return moduleComparison != 0
                            ? moduleComparison
                            : String.valueOf(left.getName()).compareTo(String.valueOf(right.getName()));
                })
                .toList();
    }

    private ThreadDefinition buildThreadDefinition(ThreadEntity thread, List<ThreadDefinition> available) {
        ThreadDefinition template = available.stream()
                .filter(definition -> thread.type != null
                        && (thread.type.equals(definition.getType())
                        || thread.type.equals(definition.getName())))
                .findFirst()
                .orElse(null);

        String moduleName = thread.module == null ? null : thread.module.name;
        String description = template == null ? "" : template.getDescription();
        ThreadDefinition definition = new ThreadDefinition(thread.name, thread.type, description, new ArrayList<>());
        definition.setModule(moduleName);
        definition.setCreatedOn(thread.createdOn);
        definition.setUpdated(thread.updated);

        List<ConfigDefinition> configs = new ArrayList<>(List.of(
                new ConfigDefinition("time", thread.time, Schedule.class, false,
                        "Schedule controlling when the thread can run."),
                new ConfigDefinition("pause", thread.pause, Duration.class, false,
                        "Pause duration between thread processing cycles."),
                new ConfigDefinition("command_limit", thread.commandLimit, false,
                        "Maximum number of commands processed concurrently; -1 means unlimited."),
                new ConfigDefinition("conditions", thread.conditions, false,
                        "Conditions that must be satisfied before the thread can run.")
        ));

        Map<String, ConfigDefinition> defaults = new java.util.LinkedHashMap<>();
        if (template != null && template.getConfigs() != null) {
            template.getConfigs().forEach(config -> defaults.put(config.getKey(), config));
        }

        Map<String, String> stored = new java.util.LinkedHashMap<>();
        if (thread.configs != null) {
            thread.configs.forEach(config -> stored.put(config.key, config.value));
        }

        defaults.forEach((key, config) -> configs.add(new ConfigDefinition(
                key,
                stored.getOrDefault(key, config.getValue()),
                configTypeForKey(key),
                config.isTemporary(),
                config.getDescription())));

        stored.forEach((key, value) -> {
            if (!defaults.containsKey(key)) {
                Class<?> type = "time".equalsIgnoreCase(key) ? Schedule.class
                        : "pause".equalsIgnoreCase(key) ? Duration.class : String.class;
                configs.add(new ConfigDefinition(key, value, type, false, ""));
            }
        });

        definition.setConfigs(configs);
        return definition;
    }

    private Class<?> configTypeForKey(String key) {
        if (TIME.equalsIgnoreCase(key)) return Schedule.class;
        if (PAUSE.equalsIgnoreCase(key)) return Duration.class;
        return String.class;
    }

    @Transactional(readOnly = true)
    public List<ConfigDefinition> listConfigs() {
        return configRepository.findAll().stream()
                .map(config -> new ConfigDefinition(
                        config.thread.module.name,
                        config.thread.name,
                        config.key,
                        config.value,
                        switch (config.key == null ? "" : config.key.toLowerCase()) {
                            case TIME -> Schedule.class;
                            case PAUSE -> Duration.class;
                            default -> String.class;
                        },
                        false,
                        ""))
                .toList();
    }

    @Transactional
    public void deleteConfig(ConfigEntry term) {
        if (isModuleSetting(term)) {
            moduleRepository.findByName(term.getModule()).ifPresent(module -> {
                if (TIME.equalsIgnoreCase(term.getKey())) {
                    module.time = DEFAULT_MODULE_TIME;
                } else {
                    module.conditions = DEFAULT_MODULE_CONDITIONS;
                }
                module.updated = LocalDateTime.now();
                moduleRepository.save(module);
            });
            return;
        }

        threadRepository.find(term.getModule(), term.getThread()).ifPresent(thread ->
                configRepository.findByThreadAndKey(thread, term.getKey())
                        .ifPresent(config -> {
                            configRepository.delete(config);
                            thread.updated = LocalDateTime.now();
                            threadRepository.save(thread);
                        }));
    }

    private boolean isModuleSetting(ConfigEntry term) {
        return term != null
                && MAIN.equals(term.getThread())
                && (TIME.equalsIgnoreCase(term.getKey()) || CONDITIONS.equalsIgnoreCase(term.getKey()));
    }

    private void updateModuleSetting(ConfigEntry term) {
        if (term.getModule() == null || term.getModule().isBlank()
                || term.getValue() == null) {
            throw new IllegalArgumentException("Module and value are required");
        }

        ModuleEntity module = moduleRepository.findByName(term.getModule())
                .orElseGet(() -> moduleRepository.save(new ModuleEntity(term.getModule())));
        String previousValue;
        if (TIME.equalsIgnoreCase(term.getKey())) {
            previousValue = module.time;
            module.time = term.getValue();
        } else {
            previousValue = module.conditions;
            module.conditions = term.getValue();
        }
        module.updated = LocalDateTime.now();
        moduleRepository.save(module);
        log.info("Updated module config: module='{}', key='{}', previousValue='{}', value='{}'.",
                module.name, term.getKey(), previousValue, term.getValue());
    }

    @Transactional
    public void deleteThread(ConfigEntry term) {
        threadRepository.find(term.getModule(), term.getThread()).ifPresent(thread -> {
            List<ConfigEntity> configs = configRepository.findByThread_Module_NameAndThread_Name(
                    term.getModule(), term.getThread());
            configRepository.deleteAll(configs);
            threadRepository.delete(thread);
            log.info("Deleted thread '{}' from module '{}' and its {} configurations",
                    term.getThread(), term.getModule(), configs.size());
        });
    }

    private ThreadEntity createThreadEntity(ConfigEntry term) {
        ModuleEntity module = moduleRepository.findByName(term.getModule())
                .orElseGet(() -> moduleRepository.save(new ModuleEntity(term.getModule())));
        ThreadEntity thread = new ThreadEntity(term.getThread(), module, ThreadType.resolve(term));
        ThreadEntity savedThread = threadRepository.save(thread);
        log.info("Created thread '{}' in module '{} as {}'", savedThread.name, savedThread.module.name, savedThread.type);
        return savedThread;
    }

    @Transactional(readOnly = true)
    public void exportConfiguration() throws IOException {
        exportConfiguration(null);
    }

    @Transactional(readOnly = true)
    public void exportConfiguration(String exportPath) throws IOException {
        String targetPath = StringUtils.isBlank(exportPath) ? "export.properties" : exportPath.trim();
        File target = new File(targetPath);
        File parent = target.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Cannot create export directory: " + parent.getAbsolutePath());
        }

        Properties exported = new Properties();
        for (ModuleEntity module : moduleRepository.findAll()) {
            String moduleName = module.name;
            exported.setProperty(moduleName + ".main.time", nullToEmpty(module.time));
            exported.setProperty(moduleName + ".main.conditions", nullToEmpty(module.conditions));
        }

        for (ThreadEntity thread : threadRepository.findAllWithModule()) {
            if (thread.module == null) {
                continue;
            }
            String prefix = thread.module.name + "." + thread.name + ".";
            exported.setProperty(prefix + TYPE, nullToEmpty(thread.type));
            exported.setProperty(prefix + TIME, nullToEmpty(thread.time));
            exported.setProperty(prefix + PAUSE, nullToEmpty(thread.pause));
            exported.setProperty(prefix + COMMAND_LIMIT, nullToEmpty(thread.commandLimit));
            exported.setProperty(prefix + CONDITIONS, nullToEmpty(thread.conditions));
        }

        for (ConfigEntity config : configRepository.findAll()) {
            if (config.thread == null || config.thread.module == null) {
                continue;
            }
            String key = config.thread.module.name + "." + config.thread.name + "." + config.key;
            exported.setProperty(key, nullToEmpty(config.value));
        }

        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(target), StandardCharsets.ISO_8859_1)) {
            exported.store(writer, "Exported configuration");
        }
        log.info("Exported {} configurations to file '{}'", exported.size(), target.getAbsolutePath());
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    @Transactional
    public void loadFromFile(String propertiesPath) throws IOException {
        List<ConfigEntry> importedConfigs = new ImportProperties().loadFromFile(propertiesPath);
        if (areConfigsChanged(configs, importedConfigs)) {
            configs = new ArrayList<>(importedConfigs);
            List<ConfigEntry> loadedConfigs = new ArrayList<>(configs);
            updateThreads(loadedConfigs);
            log.info("Loaded {} configurations from file '{}'", loadedConfigs.size(), propertiesPath);
        } else {
            log.info("No changes detected in configurations from file '{}'", propertiesPath);
        }
    }

    private List<ConfigEntry> loadConfig(String propertiesPath) throws IOException {
        List<ConfigEntry> globals = loadConfigsFromFile(propertiesPath, GLOBAL_MODULE);
        List<ConfigEntry> result = new ArrayList<>(globals);
        for (ConfigEntry term : globals)
            if(TEMPLATE.equals(term.getKey()) && !StringUtils.isEmpty(term.getValue())) {
                result.addAll(loadConfigsFromFile(term.getValue(), term.getModule()));
            }
        if (areConfigsChanged(configs, result)) {
            configs = result;
            return new ArrayList<>(configs);
        } else return null;
    }

    private boolean areConfigsChanged(List<ConfigEntry> configs, List<ConfigEntry> result) {
        if(configs.size() != result.size()) return true;
        for(int i = 0; i < configs.size(); i++)
            if (!configs.get(i).getValue().equals(result.get(i).getValue()))
                return true;
        return false;
    }

    private static List<ConfigEntry> loadConfigsFromFile(String propertiesPath, String defaultModule) throws IOException {
        File file = new File(propertiesPath);
        if(!file.exists() || !file.isFile()) throw new RuntimeException("File "+file.getAbsolutePath()+" is incorrect");

        FileInputStream fileInputStream = new FileInputStream(file);
        Properties properties = new Properties();
        properties.load(fileInputStream);
        fileInputStream.close();
        List<ConfigEntry> entries = new ArrayList<>();
        for (String key : properties.stringPropertyNames()) {
            ConfigEntry entry = parseConfigEntry(key, properties.getProperty(key), defaultModule);
            if (MAIN.equals(entry.getThread())
                    && (TIME.equalsIgnoreCase(entry.getKey()) || CONDITIONS.equalsIgnoreCase(entry.getKey()))) {
                log.info("Parsed module setting: file='{}', property='{}', module='{}', key='{}'.",
                        file.getAbsolutePath(), key, entry.getModule(), entry.getKey());
            }
            entries.add(entry);
        }
        return entries;
    }

    private static ConfigEntry parseConfigEntry(String property, String value, String defaultModule) {
        String[] parts = property.split("\\.", -1);
        ConfigEntry entry = new ConfigEntry();
        if (parts.length == 1) {
            entry.setModule(defaultModule);
            entry.setThread(MAIN);
            entry.setKey(parts[0]);
        } else if (parts.length == 2) {
            entry.setModule(defaultModule);
            entry.setThread(parts[0]);
            entry.setKey(parts[1]);
        } else if (parts.length == 3) {
            entry.setModule(parts[0]);
            entry.setThread(parts[1]);
            entry.setKey(parts[2]);
        } else {
            throw new IllegalArgumentException("Invalid configuration property key: " + property);
        }
        entry.setValue(value);
        return entry;
    }
}
