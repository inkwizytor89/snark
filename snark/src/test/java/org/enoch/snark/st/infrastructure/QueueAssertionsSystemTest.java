package org.enoch.snark.st.infrastructure;

import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.UpdateFleetEventsCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.si.QueueRunType;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;
import static org.enoch.common.type.UrlComponent.OVERVIEW;
import static org.enoch.snark.st.support.QueueAssertions.*;

@Tag("system")
class QueueAssertionsSystemTest {
    @Test
    void fleetPatternChecksRequestedFieldsAndExactShips() {
        ColonyEntity source = colony(1L);
        FleetSendCommand command = new FleetSendCommand();
        command.setSource(source);
        PlanetData target = new PlanetData(source);
        target.setPlanet(new Planet(1, 102, 16));
        command.setTarget(target);
        command.setMission(Mission.EXPEDITION);
        command.setShipsMap(ShipsMap.parse("explorer:1,transporterLarge:10"));

        assertQueue(List.of(command)).containsExactly(
                fleetSend().from(source).to("p_1_102_16")
                        .mission(Mission.EXPEDITION).ships("explorer:1,transporterLarge:10"));
        assertQueue(List.of(command)).containsExactly(fleetSend().mission(Mission.EXPEDITION));
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(
                fleetSend().ships("explorer:1")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("fleet ships");
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(
                fleetSend().from(colony(2L))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("fleet source id");
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(
                fleetSend().to("m_1_102_16")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("fleet target coordinate");
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(
                fleetSend().mission(Mission.TRANSPORT)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("fleet mission");
        assertThatIllegalArgumentException().isThrownBy(() -> fleetSend().ships("all"));
        assertThatIllegalArgumentException().isThrownBy(() -> fleetSend().ships("explorer:-1"));
        command.setShipsMap(ShipsMap.ALL_SHIPS);
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(fleetSend().ships("none")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("fleet ships must be concrete");
    }

    @Test
    void queuePatternsCheckCountTypeOrderAndUnorderedMatching() {
        var first = new LoadColoniesCommand();
        first.setRunType(QueueRunType.MAJOR);
        first.hash("load");
        var second = new UpdateFleetEventsCommand();

        assertQueue(List.of(first, second)).containsExactly(
                loadColonies().runType(QueueRunType.MAJOR).hash("load"), updateFleetEvents());
        assertQueue(List.of(second, first)).containsExactlyInAnyOrder(
                loadColonies().runType(QueueRunType.MAJOR).hash("load"), updateFleetEvents());
        assertThatThrownBy(() -> assertQueue(List.of(first, second)).containsExactly(loadColonies()))
                .isInstanceOf(AssertionError.class).hasMessageContaining("command queue size")
                .hasMessageContaining("1").hasMessageContaining("2");
        assertThatThrownBy(() -> assertQueue(List.of(first, second)).containsExactly(
                updateFleetEvents(), loadColonies()))
                .isInstanceOf(AssertionError.class).hasMessageContaining("command type")
                .hasMessageContaining("UpdateFleetEventsCommand").hasMessageContaining("LoadColoniesCommand");
        assertThatThrownBy(() -> assertQueue(List.of(first, second)).containsExactlyInAnyOrder(
                loadColonies().hash("wrong"), updateFleetEvents()))
                .isInstanceOf(AssertionError.class).hasMessageContaining("command hash")
                .hasMessageContaining("wrong").hasMessageContaining("load");
        assertThatThrownBy(() -> assertQueue(List.of(first, second)).containsExactlyInAnyOrder(
                fleetSend(), updateFleetEvents()))
                .isInstanceOf(AssertionError.class).hasMessageContaining("FleetSendCommand")
                .hasMessageContaining("LoadColoniesCommand");
        assertThatThrownBy(() -> assertQueue(List.of(first, second)).containsExactlyInAnyOrder(
                loadColonies(), loadColonies()))
                .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> assertQueue(List.of(first)).containsExactly(
                loadColonies().runType(QueueRunType.NORMAL)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("run type");

        var expedition = new FleetSendCommand();
        expedition.setMission(Mission.EXPEDITION);
        var transport = new FleetSendCommand();
        transport.setMission(Mission.TRANSPORT);
        assertQueue(List.of(expedition, transport)).containsExactlyInAnyOrder(
                fleetSend(), fleetSend().mission(Mission.EXPEDITION));
    }

    @Test
    void pagePatternChecksComponentAndColony() {
        ColonyEntity colony = colony(1L);
        var command = new OpenPageCommand(FLEETDISPATCH, colony);
        assertQueue(List.of(command)).containsExactly(openPage().component(FLEETDISPATCH).colony(colony));
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(openPage().colony(colony(2L))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("page colony id");
        assertThatThrownBy(() -> assertQueue(List.of(command)).containsExactly(openPage().component(OVERVIEW)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("page component");
        assertThat(command.colony).isSameAs(colony);
    }

    private static ColonyEntity colony(long id) {
        ColonyEntity colony = new ColonyEntity();
        colony.id = id;
        colony.galaxy = 1;
        colony.system = 1;
        colony.position = 1;
        return colony;
    }
}
