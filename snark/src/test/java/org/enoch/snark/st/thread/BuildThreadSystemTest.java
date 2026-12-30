package org.enoch.snark.st.thread;

import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.si.module.building.BuildThread;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.enoch.snark.st.support.QueueAssertions.assertQueue;
import static org.enoch.snark.st.support.QueueAssertions.build;

class BuildThreadSystemTest extends ThreadSystemTest {
    private static final Map<String, String> CONFIG = Map.of(
            "source", "p[1:100:4]", "list", "metalMine_1", "swap_transport", "false");

    @Test
    void queuesRequestedBuildingWhenItsLevelIsNotReached() {
        var colony = new CoordinateBuilder("p_1_100_4", colonies)
                .buildings(Map.of(Building.metalMine, 0L)).build();
        var worker = worker(BuildThread.class, "build", "-1", CONFIG);

        step(worker);

        assertQueue(queued()).containsExactly(build().colony(colony).technology(Building.metalMine, 1));
        assertThatThrownBy(() -> assertQueue(queued()).containsExactly(
                build().colony(colony).technology(Building.crystalMine, 1)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("build technology")
                .hasMessageContaining("crystalMine").hasMessageContaining("metalMine");
        assertThatThrownBy(() -> assertQueue(queued()).containsExactly(
                build().colony(colony).technology(Building.metalMine, 2)))
                .isInstanceOf(AssertionError.class).hasMessageContaining("build level")
                .hasMessageContaining("1").hasMessageContaining("2");
        var command = queued().getFirst();
        step(worker);
        assertThat(queued()).containsExactly(command);
        assertThatThrownBy(() -> consume(1)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("BuildCommand");
        consume(1, command);
        assertThat(colonies.findById(colony.id).orElseThrow().getBuildingLevel(Building.metalMine)).isZero();
    }

    @Test
    void doesNotQueueBuildingWhenRequestedLevelIsAlreadyReached() {
        new CoordinateBuilder("p_1_100_4", colonies)
                .buildings(Map.of(Building.metalMine, 1L)).build();
        var worker = worker(BuildThread.class, "build", "-1", CONFIG);

        step(worker);

        assertThat(queued()).isEmpty();
    }

    @Test
    void completedBuildingIsNotPlannedAgainAfterRefreshingColony() {
        var colony = new CoordinateBuilder("p_1_100_4", colonies)
                .buildings(Map.of(Building.metalMine, 0L)).build();
        var worker = worker(BuildThread.class, "build", "-1", CONFIG);
        step(worker);
        var command = queued().getFirst();
        consume(1, command);
        var changed = colonies.findById(colony.id).orElseThrow();
        changed.put(Building.metalMine, 1L);
        colonies.saveAndFlush(changed);
        assertThat(colonies.findById(colony.id).orElseThrow().getBuildingLevel(Building.metalMine)).isEqualTo(1);
        step(worker);
        step(worker);
        assertThat(queued()).isEmpty();
    }

    @Test
    void refreshedBuildingLevelAdvancesToNextRequest() {
        var colony = new CoordinateBuilder("p_1_100_4", colonies)
                .buildings(Map.of(Building.metalMine, 0L, Building.crystalMine, 0L)).build();
        var worker = worker(BuildThread.class, "build", "-1",
                Map.of("source", "p[1:100:4]", "list", "metalMine_1;crystalMine_1", "swap_transport", "false"));
        step(worker);
        assertQueue(queued()).containsExactly(build().colony(colony).technology(Building.metalMine, 1));
        consume(1, queued().getFirst());
        var changed = colonies.findById(colony.id).orElseThrow();
        changed.put(Building.metalMine, 1L);
        colonies.saveAndFlush(changed);

        step(worker);
        step(worker);

        assertQueue(queued()).containsExactly(build().colony(colony).technology(Building.crystalMine, 1));
    }

    @Test
    void removedColonyIsNotPlannedAgain() {
        var colony = new CoordinateBuilder("p_1_100_4", colonies)
                .buildings(Map.of(Building.metalMine, 0L)).build();
        var worker = worker(BuildThread.class, "build", "-1",
                Map.of("source", "planets", "list", "metalMine_1", "swap_transport", "false"));
        step(worker);
        consume(1, queued().getFirst());
        colonies.deleteById(colony.id);
        colonies.flush();

        step(worker);
        step(worker);

        assertThat(queued()).isEmpty();
    }
}
