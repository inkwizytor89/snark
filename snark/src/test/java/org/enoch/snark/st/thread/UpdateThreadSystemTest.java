package org.enoch.snark.st.thread;

import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.action.command.EmpireLoadCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.model.types.FleetDirectionType;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.QueueRunType;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.instance.si.module.update.UpdateThread;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.List;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;
import static org.enoch.snark.st.support.QueueAssertions.*;

class UpdateThreadSystemTest extends ThreadSystemTest {
    @Test
    void expiredNavigatorQueuesRefreshCommands() {
        UpdateThread worker = worker(UpdateThread.class, "update", "-1", Map.of());
        step(worker);
        assertQueue(queued()).containsExactlyInAnyOrder(
                loadColonies().runType(QueueRunType.MAJOR).hash("update_LoadColoniesCommand"),
                updateFleetEvents().runType(QueueRunType.MAJOR).hash("update_UpdateFleetEventsCommand"));
    }

    @Test
    void freshNavigatorDoesNotQueueRefresh() {
        Navigator.getInstance().informAboutEventFleets(List.of());
        UpdateThread worker = worker(UpdateThread.class, "update", "-1", Map.of());
        step(worker);
        assertThat(queued()).isEmpty();
    }

    @Test
    void configuredEmpireLoadQueuesOnlyOneCommandWhileWaiting() {
        UpdateThread worker = worker(UpdateThread.class, "update", "-1",
                Map.of(UpdateThread.EMPIRE_LOAD_DURATION, "0S"));

        step(worker);
        assertThat(queued()).filteredOn(EmpireLoadCommand.class::isInstance).hasSize(1);

        step(worker);
        assertThat(queued()).filteredOn(EmpireLoadCommand.class::isInstance).hasSize(1);
    }

    @Test
    void completedMovementRefreshesAffectedColony() {
        ColonyEntity colony = new CoordinateBuilder("p_1_100_4", colonies).build();
        EventFleet event = new EventFleet();
        event.originFleet = ColonyType.PLANET;
        event.coordsOrigin = "p[1:100:4]";
        event.destFleet = ColonyType.PLANET;
        event.destCoords = "p[1:101:4]";
        event.arrivalTime = LocalDateTime.now().minusMinutes(1);
        event.mission = Mission.TRANSPORT;
        event.iconMovement = FleetDirectionType.BACK;
        event.detailsFleet = "1";
        Navigator.getInstance().informAboutEventFleets(List.of(event));
        UpdateThread worker = worker(UpdateThread.class, "update", "-1", Map.of());
        step(worker);
        assertQueue(queued()).containsExactly(openPage().component(FLEETDISPATCH).colony(colony));
    }

    @Test
    void limitKeepsSecondCommandBufferedUntilFirstCompletes() {
        UpdateThread worker = worker(UpdateThread.class, "update", "1", Map.of());
        step(worker);
        assertThat(queued()).hasSize(1);
        var first = queued().getFirst();
        step(worker);
        assertThat(queued()).containsExactly(first);
        consume(1, first);
        assertThat(first.getStatus().getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        step(worker);
        assertThat(queued()).hasSize(1).doesNotContain(first);
        assertThat(queued().getFirst().getClass()).isNotEqualTo(first.getClass());
    }
}
