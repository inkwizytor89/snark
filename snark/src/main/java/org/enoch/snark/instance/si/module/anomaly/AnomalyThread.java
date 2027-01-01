package org.enoch.snark.instance.si.module.anomaly;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.service.AnomalyCoordinator;
import org.enoch.snark.instance.si.module.AbstractThread;

import java.time.Duration;
import java.util.List;

@RequiredArgsConstructor
@Slf4j
public class AnomalyThread extends AbstractThread {

    public static final String threadType = AnomalyDefinition.THREAD_TYPE;
    private final ConfigRepository configRepository;
    private final AnomalyCoordinator coordinator;
    private AnomalyDefinition config = new AnomalyDefinition();

    @Override
    protected void onStart() {
        super.onStart();
        config = new AnomalyDefinition();
        config.update(configRepository.findByThread_Module_NameAndThread_Name(
                threadEntity.module.name, "main"));
        config.update(threadEntity.configs);
        config.validate();
    }

    @Override
    protected void onStep() {
        if (limit == 0) return;
        List<PlanetData> sources = expressionService.evaluateCoordinates(config.getSource());
        if (sources.size() != 1 || sources.getFirst().getColony() == null) {
            throw new IllegalStateException("Anomaly source must select exactly one owned colony");
        }
        ColonyEntity source = sources.getFirst().getColony();
        if (source.cp == null) {
            throw new IllegalStateException("Anomaly source colony has no cp");
        }
        if (threadEntity.id == null || threadEntity.id <= 0) {
            throw new IllegalStateException("Anomaly thread must have a persisted ID");
        }
        String state = coordinator.step(source, config.getShips(), Duration.ofSeconds(pause.getSeconds()),
                container, threadEntity.id);
        if (state.contains("requires manual reconciliation") && !state.equals(currentStateDescription)) {
            log.warn("Thread {}: {}", threadEntity.name, state);
        }
        setCurrentStateDescription(state);
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        return config.threadConfiguration(thread, module);
    }
}
