package org.enoch.snark.instance.si.module.queuesimulator;

import lombok.extern.slf4j.Slf4j;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.enoch.snark.instance.si.CommandDeque;
import org.springframework.beans.factory.annotation.Autowired;

import static org.enoch.snark.action.command.status.ExecutionStatus.CRASHED;
import static org.enoch.snark.action.command.status.ExecutionStatus.IN_PROGRESS;

/**
 * See {@code doc/domain/thread/queue-simulator.md} for the thread's behavior and configuration.
 */
@Slf4j
public class QueueSimulatorThread extends AbstractThread {

    public static final String threadType = "queue-simulator";

    private QueueSimulatorDefinition config = new QueueSimulatorDefinition();
    private CommandDeque commandDeque;
    private final List<AbstractCommand> processedCommands = new ArrayList<>();
    private final List<AbstractCommand> pendingCommands = new ArrayList<>();
    private final Map<AbstractCommand, PendingFleet> pendingFleets = new IdentityHashMap<>();
    private final List<SimulationProblem> problems = new ArrayList<>();
    @Autowired private FleetSendSimulation fleetSendSimulation;

    public record SimulationProblem(String commandHash, String description) {}
    private record PendingFleet(Long id, Mission mission) {}

    @Override
    protected boolean shouldWaitForDeque() {
        return false;
    }

    @Override
    protected void onStart() {
        config = new QueueSimulatorDefinition();
        config.update(threadEntity.configs);
        registerDequeIfNeeded();
    }

    @Override
    protected void onStep() {
        processNextCommand();
    }

    public synchronized void processNextCommand() {
        processNextCommand(command -> {});
    }

    /** Runs the check before removing the next eligible command. */
    public synchronized void processNextCommand(Consumer<AbstractCommand> beforePoll) {
        registerDequeIfNeeded();
        AbstractCommand command = commandDeque.pool(beforePoll);
        if (command == null) {
            return;
        }

        try {
            command.getStatus().setStatus(IN_PROGRESS);
            if (pendingCommands.stream().anyMatch(pending -> pending == command)) {
                throw new IllegalStateException("Command is already awaiting completion: " + command.hash());
            }
            if (command instanceof FleetSendCommand fleetCommand) {
                int fleetCount = Math.addExact(Navigator.getFleetCount(), 1);
                int expeditionCount = fleetCommand.getMission() == Mission.EXPEDITION
                        ? Math.addExact(Navigator.getExpeditionCount(), 1) : Navigator.getExpeditionCount();
                FleetSendSimulation.DispatchResult result = fleetSendSimulation.dispatch(fleetCommand);
                Navigator.setFleetCount(fleetCount);
                if (fleetCommand.getMission() == Mission.EXPEDITION) {
                    Navigator.setExpeditionCount(expeditionCount);
                }
                pendingFleets.put(command, new PendingFleet(result.fleetId(), fleetCommand.getMission()));
                reportProblems(command, result.problems());
            }
            command.getStatus().setSuccess();
            command.getStatus().setIssue(ExecutionIssue.NO_ISSUE);
            processedCommands.add(command);
            pendingCommands.add(command);

            if (command.isFollowingAction()) {
                commandDeque.push(command.getFollowingAction().getCommand());
            }
        } catch (RuntimeException exception) {
            command.getStatus().setStatus(CRASHED);
            command.getStatus().setIssue(ExecutionIssue.OTHER);
            command.getStatus().setReason(exception.getMessage());
            problems.add(new SimulationProblem(command.hash(), "Simulation failed: " + exception));
            log.error("Failed to simulate command {}", command.hash(), exception);
            throw exception;
        } finally {
            commandDeque.release();
        }
    }

    private void registerDequeIfNeeded() {
        if (commandDeque != null) {
            return;
        }
        commandDeque = new CommandDeque();
        core.register(commandDeque);
    }

    public synchronized List<AbstractCommand> getProcessedCommands() {
        return List.copyOf(processedCommands);
    }

    public synchronized List<AbstractCommand> getPendingCommands() {
        return List.copyOf(pendingCommands);
    }

    public synchronized void completeCommand(AbstractCommand command) {
        Objects.requireNonNull(command, "command");
        int index = -1;
        for (int i = 0; i < pendingCommands.size(); i++) {
            if (pendingCommands.get(i) == command) {
                index = i;
                break;
            }
        }
        if (index < 0) throw new IllegalArgumentException("Command is not awaiting completion: " + command.hash());
        PendingFleet fleet = pendingFleets.get(command);
        if (fleet != null) {
            if (Navigator.getFleetCount() <= 0 ||
                    (fleet.mission() == Mission.EXPEDITION && Navigator.getExpeditionCount() <= 0)) {
                throw new IllegalStateException("No occupied slot for command " + command.hash());
            }
            try {
                List<String> negative = fleetSendSimulation.complete(fleet.id());
                Navigator.setFleetCount(Navigator.getFleetCount() - 1);
                if (fleet.mission() == Mission.EXPEDITION) {
                    Navigator.setExpeditionCount(Navigator.getExpeditionCount() - 1);
                }
                reportProblems(command, negative);
            } catch (RuntimeException exception) {
                problems.add(new SimulationProblem(command.hash(), "Completion failed: " + exception));
                log.error("Failed to complete command {}", command.hash(), exception);
                throw exception;
            }
            pendingFleets.remove(command);
        }
        pendingCommands.remove(index);
    }

    public synchronized void completeAllCommands() {
        for (AbstractCommand command : List.copyOf(pendingCommands)) {
            completeCommand(command);
        }
    }

    private void reportProblems(AbstractCommand command, List<String> descriptions) {
        descriptions.forEach(description -> {
            problems.add(new SimulationProblem(command.hash(), description));
            log.warn("Simulation problem for {}: {}", command.hash(), description);
        });
    }

    public synchronized List<SimulationProblem> getProblems() {
        return List.copyOf(problems);
    }

    public synchronized CommandDeque getCommandDeque() {
        registerDequeIfNeeded();
        return commandDeque;
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        if (threadEntity != null) {
            config = new QueueSimulatorDefinition();
            config.update(threadEntity.configs);
        }
        return config.threadConfiguration(threadEntity.name, threadEntity.module.name);
    }
}
