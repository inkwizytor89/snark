package org.enoch.snark.instance.si.module.define;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.util.Strings;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.instance.si.module.AbstractThread;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.enoch.snark.instance.si.module.ThreadMap.*;

/**
 * See {@code doc/domain/thread/define.md} for the thread's behavior and configuration.
 */
@Slf4j
@RequiredArgsConstructor
public class DefineThread extends AbstractThread {

    public static final String threadType = DefineDefinition.THREAD_TYPE;
    public static final String NOT_NULL_STRATEGY = DefineDefinition.NOT_NULL_STRATEGY;
    public static final String ARRAY_SEPARATOR = ";";

    private final CacheEntryRepository cacheEntryRepository;
    private final ConfigRepository configRepository;
    private DefineDefinition config;

    @Override
    protected void onStart() {
        super.onStart();
        config = new DefineDefinition();
        config.update(configRepository.findByThread_Module_NameAndThread_Name(
                threadEntity.module.name, "main"));
        config.update(threadEntity.configs);
    }

    @Override
    protected void onStep() {
        //todo on start write in debug all tables and fields
        //todo remove older als one week
        Set<String> ignoredKeys = Set.of(MODULE, NAME, TYPE, PAUSE, TIME, COMMAND_LIMIT, CONDITIONS, STRATEGY);
        threadEntity.configs.stream()
                .filter(threadConfig -> !ignoredKeys.contains(threadConfig.key))
                .forEach(threadConfig -> {
                    Object evaluated = expressionService.evaluate(threadConfig.value, Map.of(), Object.class);
                    String result = evaluated instanceof List<?> values
                            ? values.stream().map(String::valueOf).collect(Collectors.joining(ARRAY_SEPARATOR))
                            : evaluated == null ? "" : evaluated.toString();
                    String strategy = config.getStrategy() == null
                            ? Strings.EMPTY
                            : config.getStrategy().toLowerCase();
                    if(StringUtils.isEmpty(result) && NOT_NULL_STRATEGY.equals(strategy)) {
                        return;
                    }
                    String oldValue = cacheEntryRepository.getValue(threadConfig.key);
                    if(oldValue == null || !oldValue.equals(result)) {
                        cacheEntryRepository.setValue(threadConfig.key, result);
                    }
                });
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        return config.threadConfiguration(threadEntity.name, threadEntity.module.name);
    }
}
