package org.enoch.snark.st.thread;

import org.enoch.common.type.Ship;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.instance.si.module.expedition.ExpeditionThread;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.snark.st.support.QueueAssertions.assertQueue;
import static org.enoch.snark.st.support.QueueAssertions.fleetSend;

class ExpeditionThreadSystemTest extends ThreadSystemTest {
    @Autowired FleetRepository fleets;

    private static final Map<String, String> CONFIG = Map.of(
            "source", "p[1:100:4];p[1:101:4]",
            "ships", "explorer:1,transporterLarge:10",
            "system_shift", "2");

    @Test
    void selectsEligibleColonyAndAvoidsDuplicatePendingExpeditions() {
        ColonyEntity first = new CoordinateBuilder("p_1_100_4", colonies)
                .ships("explorer:1,transporterLarge:10").build();
        ColonyEntity second = new CoordinateBuilder("p_1_101_4", colonies)
                .ships("transporterLarge:10").build();
        Navigator.setExpeditionMax(1);
        ExpeditionThread worker = worker(ExpeditionThread.class, "expedition", "-1", CONFIG);

        step(worker);
        assertQueue(queued()).containsExactly(
                fleetSend().from(first).to("p_1_102_16")
                        .mission(Mission.EXPEDITION).ships("explorer:1,transporterLarge:10"));
        var pending = queued().getFirst();
        step(worker);
        assertThat(queued()).containsExactly(pending);
        consume(1);
        assertThat(queued()).isEmpty();
        simulator.completeCommand(pending);

        moveExplorerBetweenColonies(first, second);
        planNextExpeditionAfterPreviousCommand(worker);
        assertQueue(queued()).containsExactly(
                fleetSend().from(second).to("p_1_103_16").mission(Mission.EXPEDITION));
    }

    @Test
    void queuesNoExpeditionWhenNoSlotIsAvailable() {
        new CoordinateBuilder("p_1_100_4", colonies)
                .ships("explorer:1,transporterLarge:10").build();
        ExpeditionThread worker = worker(ExpeditionThread.class, "expedition", "-1", CONFIG);
        step(worker);
        assertThat(queued()).isEmpty();
    }

    @Test
    void balancesThirteenExpeditionsAcrossNineColoniesWithSufficientShips() {
        List<ColonyEntity> sources = coloniesWithEnoughShipsForExpeditions();
        ExpeditionThread worker = expeditionWorker(sources, 13);

        sendExpeditions(worker, sources, 13, command ->
                assertThat(command.getShipsMap()).containsEntry(Ship.explorer, 1L)
                        .containsEntry(Ship.transporterLarge, 1000L).hasSize(2));

        Map<Long, Long> counts = expeditionCountsByColony();
        assertThat(counts).hasSize(9).containsOnlyKeys(sources.stream().map(colony -> colony.id).toArray(Long[]::new));
        assertThat(counts.values()).filteredOn(count -> count == 1L).hasSize(5);
        assertThat(counts.values()).filteredOn(count -> count == 2L).hasSize(4);
        assertShipsDeductedForEachExpedition(sources, counts);
        assertAllSlotsFilledAndNoMoreExpeditions(worker, 13);
    }

    @Test
    void usesAllAvailableLargeTransportersWhenColoniesHaveInsufficientShips() {
        List<ColonyEntity> sources = List.of(
                new CoordinateBuilder("p_1_100_4", colonies).ships("explorer:11,transporterLarge:113").build(),
                new CoordinateBuilder("p_1_101_4", colonies).ships("explorer:15,transporterLarge:257").build(),
                new CoordinateBuilder("p_1_102_4", colonies).ships("explorer:20,transporterLarge:500").build());
        ExpeditionThread worker = expeditionWorker(sources, 7);

        sendExpeditions(worker, sources, 7, this::assertExpeditionUsesAvailableShips);

        assertThat(fleets.findAll()).hasSize(7).allSatisfy(fleet -> {
            assertThat(fleet.mission).isEqualTo(Mission.EXPEDITION);
            assertThat(fleet.explorer).isEqualTo(1);
        });
        assertThat(fleets.findAll().stream().mapToLong(fleet -> fleet.transporterLarge).sum()).isEqualTo(870);
        assertAllLargeTransportersWereUsed(sources);
        assertAllSlotsFilledAndNoMoreExpeditions(worker, 7);
    }

    private void moveExplorerBetweenColonies(ColonyEntity first, ColonyEntity second) {
        first.explorer = 0L;
        second.explorer = 1L;
        colonies.saveAndFlush(first);
        colonies.saveAndFlush(second);
    }

    private List<ColonyEntity> coloniesWithEnoughShipsForExpeditions() {
        List<ColonyEntity> sources = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            sources.add(new CoordinateBuilder("p_1_" + (100 + i) + "_4", colonies)
                    .ships("explorer:" + (12 + i % 8) + ",transporterLarge:" + (20_000 + i * 1_250))
                    .build());
        }
        return sources;
    }

    private ExpeditionThread expeditionWorker(List<ColonyEntity> sources, int slots) {
        String sourceExpression = sources.stream()
                .map(colony -> "p[" + colony.galaxy + ":" + colony.system + ":" + colony.position + "]")
                .collect(Collectors.joining(";"));
        Navigator.setFleetMax(slots);
        Navigator.setExpeditionMax(slots);
        return worker(ExpeditionThread.class, "expedition", "-1", Map.of(
                "source", sourceExpression,
                "ships", "explorer:1,transporterLarge:1000",
                "system_shift", "0"));
    }

    private void sendExpeditions(ExpeditionThread worker, List<ColonyEntity> sources, int count,
                                 Consumer<FleetSendCommand> assertShips) {
        for (int sent = 0; sent < count; sent++) {
            if (sent == 0) {
                step(worker);
            } else {
                planNextExpeditionAfterPreviousCommand(worker);
            }
            assertThat(queued()).singleElement().isInstanceOf(FleetSendCommand.class);
            FleetSendCommand command = (FleetSendCommand) queued().getFirst();
            ColonyEntity source = colonies.findById(command.getSource().id).orElseThrow();
            assertThat(sources).extracting(colony -> colony.id).contains(source.id);
            assertQueue(queued()).containsExactly(
                    fleetSend().from(source).to("p_1_" + source.system + "_16").mission(Mission.EXPEDITION));
            assertShips.accept(command);
            consume(1);
        }
    }

    private void planNextExpeditionAfterPreviousCommand(ExpeditionThread worker) {
        step(worker);
        assertThat(queued()).isEmpty();
        step(worker);
    }

    private void assertExpeditionUsesAvailableShips(FleetSendCommand command) {
        ColonyEntity source = colonies.findById(command.getSource().id).orElseThrow();
        long transporters = command.getShipsMap().shipCount(Ship.transporterLarge);
        assertThat(transporters).isPositive().isLessThanOrEqualTo(source.transporterLarge);
        assertThat(command.getShipsMap().shipCount(Ship.explorer)).isEqualTo(1);
        assertThat(command.getShipsMap().keySet()).allMatch(
                ship -> ship == Ship.explorer || ship == Ship.transporterLarge || ship == Ship.transporterSmall);
        assertThat(command.getShipsMap().shipCount(Ship.transporterSmall)).isZero();
    }

    private Map<Long, Long> expeditionCountsByColony() {
        return fleets.findAll().stream()
                .collect(Collectors.groupingBy(fleet -> fleet.source.id, Collectors.counting()));
    }

    private void assertShipsDeductedForEachExpedition(List<ColonyEntity> sources, Map<Long, Long> counts) {
        for (ColonyEntity initial : sources) {
            ColonyEntity stored = colonies.findById(initial.id).orElseThrow();
            long sent = counts.get(stored.id);
            assertThat(stored.explorer).isEqualTo(initial.explorer - sent);
            assertThat(stored.transporterLarge).isEqualTo(initial.transporterLarge - sent * 1_000);
        }
    }

    private void assertAllLargeTransportersWereUsed(List<ColonyEntity> sources) {
        for (ColonyEntity source : sources) {
            assertThat(colonies.findById(source.id).orElseThrow().transporterLarge).isZero();
        }
    }

    private void assertAllSlotsFilledAndNoMoreExpeditions(ExpeditionThread worker, int expectedCount) {
        assertThat(simulator.getProcessedCommands()).hasSize(expectedCount);
        assertThat(Navigator.getExpeditionFreeSlots()).isZero();
        step(worker);
        assertThat(queued()).isEmpty();
    }
}
