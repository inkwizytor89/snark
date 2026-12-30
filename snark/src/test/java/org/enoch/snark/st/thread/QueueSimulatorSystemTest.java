package org.enoch.snark.st.thread;

import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueueSimulatorSystemTest extends ThreadSystemTest {
    @Autowired FleetRepository fleets;

    @Test
    void transportsResourcesToKnownColonyAndRecordsFleet() {
        var source = colony("p_1_100_4");
        var target = colony("m_1_101_4");
        var command = send(source, target.toPlanet(), Mission.TRANSPORT, "explorer:1,transporterLarge:3",
                new Resources(100, 200, 300));
        core.push(command);
        consume(1);

        assertBalance(source, 1, 7, 900, 800, 700);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
        assertThat(simulator.getPendingCommands()).containsExactly(command);
        var fleet = fleets.findAll().getFirst();
        assertThat(fleet.source.id).isEqualTo(source.id);
        assertThat(fleet.getTarget()).isEqualTo(target.toPlanet());
        assertThat(fleet.getShips().get(org.enoch.common.type.Ship.transporterLarge)).isEqualTo(3);
        assertThat(fleet.metal).isEqualTo(100);
        assertThat(fleet.crystal).isEqualTo(200);
        assertThat(fleet.deuterium).isEqualTo(300);
        assertThat(Navigator.getFleetCount()).isEqualTo(1);
        assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        simulator.completeCommand(command);
        assertBalance(source, 2, 10, 900, 800, 700);
        assertBalance(target, 2, 10, 1100, 1200, 1300);
        assertThat(simulator.getPendingCommands()).isEmpty();
        assertThat(Navigator.getFleetCount()).isZero();
        assertThat(fleets.findAll().getFirst().back).isNotNull();
        assertThatThrownBy(() -> simulator.completeCommand(command)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void stationsShipsAndResourcesOnKnownColony() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        var command = send(source, target.toPlanet(), Mission.STATIONED, "explorer:1,transporterLarge:3",
                new Resources(100, 200, 300));
        core.push(command);
        consume(1);
        assertBalance(source, 1, 7, 900, 800, 700);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
        simulator.completeCommand(command);
        assertBalance(target, 3, 13, 1100, 1200, 1300);
        assertBalance(source, 1, 7, 900, 800, 700);
        assertThat(Navigator.getFleetCount()).isZero();
    }

    @Test
    void completesOnlySelectedCommandAndThenAllRemainingCommands() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        Navigator.setFleetMax(2);
        var transport = send(source, target.toPlanet(), Mission.TRANSPORT, "explorer:1,transporterLarge:3",
                new Resources(100, 200, 300));
        var station = send(source, target.toPlanet(), Mission.STATIONED, "explorer:1,transporterLarge:3",
                new Resources(100, 200, 300));
        core.push(transport);
        consume(1);
        core.push(station);
        consume(1);
        assertThat(simulator.getPendingCommands()).containsExactly(transport, station);
        assertBalance(source, 0, 4, 800, 600, 400);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
        simulator.completeCommand(station);
        assertBalance(source, 0, 4, 800, 600, 400);
        assertBalance(target, 3, 13, 1100, 1200, 1300);
        assertThat(simulator.getPendingCommands()).containsExactly(transport);
        assertThat(Navigator.getFleetCount()).isEqualTo(1);
        simulator.completeAllCommands();
        assertBalance(source, 1, 7, 800, 600, 400);
        assertBalance(target, 3, 13, 1200, 1400, 1600);
        assertThat(simulator.getPendingCommands()).isEmpty();
        assertThat(simulator.getProcessedCommands()).containsExactly(transport, station);
        assertThat(Navigator.getFleetCount()).isZero();
        simulator.completeAllCommands();
        assertThat(fleets.findAll()).hasSize(2);
        assertThat(simulator.getProblems()).isEmpty();
    }

    @Test
    void reportsNegativeBalancesBeforeCompletion() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        core.push(send(source, target.toPlanet(), Mission.STATIONED, "explorer:3",
                new Resources(1100, 0, 0)));
        simulator.processNextCommand();
        assertBalance(source, -1, 10, -100, 1000, 1000);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
        assertThat(simulator.getProblems()).hasSize(2);
    }

    @Test
    void doesNotCreateColonyForForeignTargetOrDeliverForOtherMissions() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        Navigator.setFleetMax(2);
        var foreign = send(source, Planet.fromUnderscoreString("p_1_102_4"), Mission.TRANSPORT,
                "explorer:1", new Resources(100, 0, 0));
        core.push(foreign);
        consume(1);
        var attack = send(source, target.toPlanet(), Mission.ATTACK, "explorer:1", new Resources(100, 0, 0));
        core.push(attack);
        consume(1);
        assertThat(colonies.count()).isEqualTo(2);
        assertBalance(source, 0, 10, 800, 1000, 1000);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
        simulator.completeAllCommands();
        assertThat(colonies.count()).isEqualTo(2);
        assertBalance(source, 2, 10, 900, 1000, 1000);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
    }

    @Test
    void reportsNegativeBalancesButContinuesProcessing() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        var command = send(source, target.toPlanet(), Mission.TRANSPORT, "explorer:3,transporterLarge:11",
                new Resources(1100, 1200, 1300));
        var next = new LoadColoniesCommand();
        command.setNext(next);
        core.push(command);
        simulator.processNextCommand();
        assertThat(simulator.getProblems()).hasSize(5);
        assertThat(simulator.getProblems()).anySatisfy(problem -> assertThat(problem.description()).contains("explorer: -1"));
        assertBalance(source, -1, -1, -100, -200, -300);
        assertBalance(target, 2, 10, 1000, 1000, 1000);
        assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        assertThat(queued()).containsExactly(next);
        simulator.processNextCommand();
        assertThat(next.getStatus().getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
    }

    @Test
    void resolvesAllShipsAndResourcesWithLeaveValues() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        var command = send(source, target.toPlanet(), Mission.STATIONED, "all", Resources.everything);
        command.setLeaveShipsMap(ShipsMap.parse("explorer:1,transporterLarge:4"));
        command.setLeaveResources(new Resources(100, 200, 300));
        core.push(command);
        consume(1);
        assertBalance(source, 1, 4, 100, 200, 300);
        simulator.completeCommand(command);
        assertBalance(target, 3, 16, 1900, 1800, 1700);
    }

    @Test
    void rollsBackInvalidCommandAndRecordsFailure() {
        var source = colony("p_1_100_4");
        var command = send(source, Planet.fromUnderscoreString("p_1_101_4"), Mission.TRANSPORT,
                "explorer:1", new Resources(-3, 0, 0));
        core.push(command);
        assertThatThrownBy(simulator::processNextCommand).isInstanceOf(IllegalArgumentException.class);
        assertBalance(source, 2, 10, 1000, 1000, 1000);
        assertThat(fleets.count()).isZero();
        assertThat(command.getStatus().getStatus()).isEqualTo(ExecutionStatus.CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ExecutionIssue.OTHER);
        assertThat(simulator.getProblems()).hasSize(1);
    }

    @Test
    void completionCanBeRetriedWhenDestinationBalanceIsUnknown() {
        var source = colony("p_1_100_4");
        var target = new CoordinateBuilder("p_1_101_4", colonies).build();
        var command = send(source, target.toPlanet(), Mission.TRANSPORT, "explorer:1",
                new Resources(100, 0, 0));
        core.push(command);
        consume(1);
        assertThatThrownBy(() -> simulator.completeCommand(command))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("destination metal");
        assertBalance(source, 1, 10, 900, 1000, 1000);
        assertThat(colonies.findById(target.id).orElseThrow().metal).isNull();
        assertThat(fleets.count()).isEqualTo(1);
        assertThat(Navigator.getFleetCount()).isEqualTo(1);
        assertThat(simulator.getPendingCommands()).containsExactly(command);
        assertThat(simulator.getProblems()).hasSize(1);
        var storedTarget = colonies.findById(target.id).orElseThrow();
        storedTarget.metal = 0L;
        colonies.saveAndFlush(storedTarget);
        simulator.completeCommand(command);
        assertThat(colonies.findById(target.id).orElseThrow().metal).isEqualTo(100);
        assertBalance(source, 2, 10, 900, 1000, 1000);
        assertThat(Navigator.getFleetCount()).isZero();
    }

    @Test
    void completeAllStopsAtFailureAndKeepsRemainingCommandsPending() {
        var source = colony("p_1_100_4");
        var known = colony("p_1_101_4");
        var unknown = new CoordinateBuilder("p_1_102_4", colonies).build();
        Navigator.setFleetMax(2);
        var first = send(source, known.toPlanet(), Mission.TRANSPORT, "explorer:1",
                new Resources(100, 0, 0));
        var second = send(source, unknown.toPlanet(), Mission.TRANSPORT, "explorer:1",
                new Resources(100, 0, 0));
        core.push(first);
        consume(1);
        core.push(second);
        consume(1);

        assertThatThrownBy(simulator::completeAllCommands)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("destination metal");
        assertBalance(source, 1, 10, 800, 1000, 1000);
        assertBalance(known, 2, 10, 1100, 1000, 1000);
        assertThat(simulator.getPendingCommands()).containsExactly(second);
        assertThat(Navigator.getFleetCount()).isEqualTo(1);
        assertThat(simulator.getProblems()).hasSize(1);
    }

    @Test
    void preservesBalancesWhenStationingAtSameColony() {
        var source = colony("p_1_100_4");
        var command = send(source, source.toPlanet(), Mission.STATIONED, "explorer:1",
                new Resources(100, 200, 300));
        core.push(command);
        consume(1);
        assertBalance(source, 1, 10, 900, 800, 700);
        simulator.completeCommand(command);
        assertBalance(source, 2, 10, 1000, 1000, 1000);
    }

    @Test
    void expeditionCompletionReturnsShipsAndCargoAndFreesBothSlots() {
        var source = colony("p_1_100_4");
        Navigator.setExpeditionMax(1);
        var command = send(source, Planet.fromUnderscoreString("p_1_100_16"), Mission.EXPEDITION,
                "explorer:1,transporterLarge:3", new Resources(100, 200, 300));
        core.push(command);
        consume(1);
        assertBalance(source, 1, 7, 900, 800, 700);
        assertThat(Navigator.getExpeditionFreeSlots()).isZero();
        command.setMission(Mission.STATIONED);
        command.setShipsMap(ShipsMap.parse("explorer:2"));
        command.setResources(new Resources(0, 0, 0));
        simulator.completeCommand(command);
        assertBalance(source, 2, 10, 1000, 1000, 1000);
        assertThat(Navigator.getFleetCount()).isZero();
        assertThat(Navigator.getExpeditionCount()).isZero();
        assertThat(Navigator.getExpeditionFreeSlots()).isEqualTo(1);
    }

    @Test
    void remembersNonFleetCommandsAndRejectsUnknownCommands() {
        var command = new LoadColoniesCommand();
        core.push(command);
        consume(1, command);
        var snapshot = simulator.getPendingCommands();
        assertThat(snapshot).containsExactly(command);
        assertThatThrownBy(snapshot::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> simulator.completeCommand(new LoadColoniesCommand()))
                .isInstanceOf(IllegalArgumentException.class);
        simulator.completeAllCommands();
        assertThat(snapshot).containsExactly(command);
        assertThat(simulator.getPendingCommands()).isEmpty();
        assertThat(simulator.getProcessedCommands()).containsExactly(command);
    }

    @Test
    void followingCommandRequiresAcceptanceAfterSimulatedFleetDispatch() {
        var source = colony("p_1_100_4");
        var target = colony("p_1_101_4");
        var fleet = send(source, target.toPlanet(), Mission.TRANSPORT, "explorer:1",
                new Resources(100, 0, 0));
        var follow = new LoadColoniesCommand();
        fleet.setNext(follow);
        core.push(fleet);

        assertThatThrownBy(() -> consume(2)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("LoadColoniesCommand");
        assertThat(simulator.getProcessedCommands()).containsExactly(fleet);
        assertThat(queued()).containsExactly(follow);
        consume(1, follow);
        assertThat(simulator.getProcessedCommands()).containsExactly(fleet, follow);
    }

    private ColonyEntity colony(String coordinate) {
        return new CoordinateBuilder(coordinate, colonies)
                .ships("explorer:2,transporterLarge:10").resources("m1000 c1000 d1000").build();
    }

    private FleetSendCommand send(ColonyEntity source, Planet target, Mission mission, String ships, Resources resources) {
        var command = new FleetSendCommand();
        command.setSource(source);
        command.setTarget(new PlanetData(new TargetEntity(target)));
        command.setMission(mission);
        command.setShipsMap(ShipsMap.parse(ships));
        command.setResources(resources);
        return command;
    }

    private void assertBalance(ColonyEntity colony, long explorer, long transporter, long metal, long crystal, long deuterium) {
        ColonyEntity stored = colonies.findById(colony.id).orElseThrow();
        assertThat(stored.explorer).isEqualTo(explorer);
        assertThat(stored.transporterLarge).isEqualTo(transporter);
        assertThat(stored.metal).isEqualTo(metal);
        assertThat(stored.crystal).isEqualTo(crystal);
        assertThat(stored.deuterium).isEqualTo(deuterium);
    }

}
