package org.enoch.snark.instance.si.module.anomaly;

import org.enoch.common.type.Ship;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.service.AnomalyWorkflowStore.Workflow;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnomalyFleetFactoryTest {
    @Test
    void createsFleetCommandFromPersistedDiscovery() {
        ColonyEntity source = source();
        var command = AnomalyFleetFactory.create(source,
                new Workflow("READY", 12, "explorer:1,transporterLarge:10", "42", 4, 155, 15, 1L));

        assertThat(command.getSource()).isSameAs(source);
        assertThat(command.getTarget().getPlanet()).isEqualTo(new Planet(4, 155, 15));
        assertThat(command.getMission()).isEqualTo(Mission.ANOMALY);
        assertThat(command.getShipsMap()).containsEntry(Ship.explorer, 1L).containsEntry(Ship.transporterLarge, 10L);
        assertThat(command.hash()).contains("42");
    }

    @Test
    void refusesOtherSourcesUnresolvedWorkflowsAndInvalidTargets() {
        assertThatThrownBy(() -> AnomalyFleetFactory.create(source(),
                new Workflow("SCANNING", 12, "explorer:1", null, null, null, null, 1L)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AnomalyFleetFactory.create(source(),
                new Workflow("READY", 13, "explorer:1", "42", 4, 155, 15, 1L)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AnomalyFleetFactory.create(source(),
                new Workflow("READY", 12, "explorer:1", "42", 4, 155, 99, 1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ColonyEntity source() {
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        source.galaxy = 1;
        source.system = 2;
        source.position = 3;
        return source;
    }
}
