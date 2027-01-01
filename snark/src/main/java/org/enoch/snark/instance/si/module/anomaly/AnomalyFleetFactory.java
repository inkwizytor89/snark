package org.enoch.snark.instance.si.module.anomaly;

import org.enoch.snark.action.command.AnomalyFleetSendCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.service.AnomalyWorkflowStore;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.util.Objects;

public final class AnomalyFleetFactory {
    private AnomalyFleetFactory() {
    }

    public static AnomalyFleetSendCommand create(ColonyEntity source, AnomalyWorkflowStore.Workflow workflow) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(workflow, "workflow");
        if (!"READY".equals(workflow.phase()) || source.cp == null || source.cp != workflow.sourceCp()) {
            throw new IllegalStateException("Anomaly workflow is not ready for this source colony");
        }
        var target = new Planet(workflow.galaxy(), workflow.system(), workflow.position());
        var discovery = new AnomalyDiscovery(workflow.missionId(), target);
        AnomalyFleetSendCommand command = new AnomalyFleetSendCommand(discovery.missionId());
        command.setSource(source);
        command.setTarget(new PlanetData(new TargetEntity(discovery.target())));
        command.setMission(Mission.ANOMALY);
        command.setShipsMap(AnomalyDefinition.parseShips(workflow.ships()));
        command.generateHash(AnomalyDefinition.THREAD_TYPE, discovery.missionId());
        return command;
    }
}
