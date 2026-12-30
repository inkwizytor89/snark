package org.enoch.snark.instance.si.module;

import org.enoch.common.type.Ship;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.instance.si.module.expedition.ExpeditionThread;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ExpeditionThreadSystemTest extends ThreadSystemTest {
    private static final Map<String, String> CONFIG = Map.of(
            "source", "p[1:100:4];p[1:101:4]",
            "ships", "explorer:1,transporterLarge:10",
            "system_shift", "2");

    @Test
    void createsConfiguredExpeditionAndReactsToChangedColony() {
        ColonyEntity first = colony(1, 100, 1, 10);
        ColonyEntity second = colony(2, 101, 0, 10);
        Navigator.setExpeditionMax(1);
        ExpeditionThread worker = worker(ExpeditionThread.class, "expedition", "-1", CONFIG);

        step(worker);
        assertThat(queued()).singleElement().isInstanceOfSatisfying(FleetSendCommand.class, command -> {
            assertThat(command.getSource().id).isEqualTo(first.id);
            assertThat(command.getTarget().getPlanet()).isEqualTo(new Planet(1, 102, 16));
            assertThat(command.getMission()).isEqualTo(Mission.EXPEDITION);
            assertThat(command.getShipsMap().shipCount(Ship.explorer)).isEqualTo(1L);
            assertThat(command.getShipsMap().shipCount(Ship.transporterLarge)).isEqualTo(10L);
        });
        var pending = queued().getFirst();
        step(worker);
        assertThat(queued()).containsExactly(pending);
        consume(1);
        assertThat(queued()).isEmpty();

        first.explorer = 0L;
        second.explorer = 1L;
        colonies.saveAndFlush(first);
        colonies.saveAndFlush(second);
        step(worker);
        assertThat(queued()).isEmpty();
        step(worker);
        assertThat(queued()).singleElement().isInstanceOfSatisfying(FleetSendCommand.class, command -> {
            assertThat(command.getSource().id).isEqualTo(second.id);
            assertThat(command.getTarget().getPlanet()).isEqualTo(new Planet(1, 103, 16));
            assertThat(command.getMission()).isEqualTo(Mission.EXPEDITION);
        });
    }

    @Test
    void noExpeditionSlotProducesNoCommands() {
        colony(1, 100, 1, 10);
        ExpeditionThread worker = worker(ExpeditionThread.class, "expedition", "-1", CONFIG);
        step(worker);
        assertThat(queued()).isEmpty();
    }
}
