package org.enoch.snark.st.thread;

import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.instance.model.to.EventFleet;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.model.types.FleetDirectionType;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.QueueRunType;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.instance.si.module.defense.DefenseThread;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DefenseThreadSystemTest extends ThreadSystemTest {
    @Test
    void incomingHostileFleetTriggersAlarmAndRetreat() {
        var alarm = recordAlarmEvents();
        var source = new CoordinateBuilder("p_1_100_4", colonies).ships("explorer:2").build();
        var target = new CoordinateBuilder("m_1_101_4", colonies).build();
        Navigator.getInstance().informAboutEventFleets(List.of(hostileFleet()));
        var worker = worker(DefenseThread.class, "defense", "-1", Map.of("alarm", "test.wav"));

        step(worker);

        assertThat(alarm).containsExactly("start:test.wav");
        assertThat(queued()).singleElement().isInstanceOfSatisfying(FleetSendCommand.class, command -> {
            assertThat(command.getSource().id).isEqualTo(source.id);
            assertThat(command.getTarget().getPlanet()).isEqualTo(target.toPlanet());
            assertThat(command.getMission()).isEqualTo(Mission.STATIONED);
            assertThat(command.getShipsMap()).isSameAs(ShipsMap.ALL_SHIPS);
            assertThat(command.getRunType()).isEqualTo(QueueRunType.CRITICAL);
        });
    }

    @Test
    void noHostileFleetProducesNoRetreatAndStopsAlarm() {
        var alarm = recordAlarmEvents();
        Navigator.getInstance().informAboutEventFleets(List.of());
        var worker = worker(DefenseThread.class, "defense", "-1", Map.of());

        step(worker);

        assertThat(queued()).isEmpty();
        assertThat(alarm).containsExactly("stop");
    }

    private EventFleet hostileFleet() {
        var event = new EventFleet();
        event.isHostile = true;
        event.mission = Mission.ATTACK;
        event.detailsFleet = "4000";
        event.arrivalTime = LocalDateTime.now().plusSeconds(30);
        event.iconMovement = FleetDirectionType.THERE;
        event.originFleet = ColonyType.PLANET;
        event.coordsOrigin = "p[1:99:4]";
        event.destFleet = ColonyType.PLANET;
        event.destCoords = "p[1:100:4]";
        return event;
    }
}
