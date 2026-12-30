package org.enoch.snark.st.thread;

import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.instance.si.module.fleet.FleetThread;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.snark.st.support.QueueAssertions.assertQueue;
import static org.enoch.snark.st.support.QueueAssertions.fleetSend;

class FleetThreadSystemTest extends ThreadSystemTest {
    private static final Map<String, String> CONFIG = Map.of(
            "source", "p[1:100:4]", "target", "p[1:101:4]",
            "mission", "TRANSPORT", "ships_wave", "transporterLarge:3",
            "resources", "m100 c200 d300");

    @Test
    void transportMovesConfiguredCargoOnlyAfterCompletion() {
        var source = new CoordinateBuilder("p_1_100_4", colonies)
                .ships("transporterLarge:5").resources("m1000 c1000 d1000").build();
        var target = new CoordinateBuilder("p_1_101_4", colonies)
                .resources("m1000 c1000 d1000").build();
        var worker = worker(FleetThread.class, "fleet", "-1", CONFIG);

        step(worker);
        assertQueue(queued()).containsExactly(
                fleetSend().from(source).to("p_1_101_4").mission(Mission.TRANSPORT)
                        .ships("transporterLarge:3"));
        var command = queued().getFirst();
        consume(1);
        assertThat(colonies.findById(source.id).orElseThrow().metal).isEqualTo(900);
        assertThat(colonies.findById(target.id).orElseThrow().metal).isEqualTo(1000);
        simulator.completeCommand(command);
        var delivered = colonies.findById(target.id).orElseThrow();
        assertThat(delivered.metal).isEqualTo(1100);
        assertThat(delivered.crystal).isEqualTo(1200);
        assertThat(delivered.deuterium).isEqualTo(1300);
        assertThat(Navigator.getFleetCount()).isZero();
    }

    @Test
    void dryRunDoesNotQueueDispatch() {
        new CoordinateBuilder("p_1_100_4", colonies)
                .ships("transporterLarge:5").resources("m1000 c1000 d1000").build();
        new CoordinateBuilder("p_1_101_4", colonies).build();
        var config = new java.util.HashMap<>(CONFIG);
        config.put("dry_run", "true");
        var worker = worker(FleetThread.class, "fleet", "-1", config);

        step(worker);

        assertThat(queued()).isEmpty();
    }
}
