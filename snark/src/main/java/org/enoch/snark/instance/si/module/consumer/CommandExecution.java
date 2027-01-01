package org.enoch.snark.instance.si.module.consumer;

import org.enoch.snark.action.command.AbstractCommand;
import org.enoch.snark.action.command.status.CommandStatus;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.processor.CommandProcessor;
import org.enoch.snark.common.WaitingThread;
import org.enoch.snark.instance.model.exception.FleetIsCurrentlyInCombatException;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;

import java.util.function.Supplier;

import static org.enoch.snark.action.command.status.ExecutionIssue.*;
import static org.enoch.snark.action.command.status.ExecutionStatus.*;

public final class CommandExecution {
    private CommandExecution() {
    }

    public static void resolve(AbstractCommand command, BrowserActionSession session,
                               CommandProcessor processor, CommandDeque queue) {
        if (command == null) return;
        BrowserActionAttempt attempt = session.beginCommand();
        resolve(command, attempt, () -> processor.execute(session, command), session::endCommand, queue);
    }

    public static void resolve(AbstractCommand command, BrowserActionAttempt attempt,
                               Supplier<ExecutionIssue> execute, Runnable endCommand, CommandDeque queue) {
        command.getStatus().setStatus(IN_PROGRESS);
        command.getStatus().setReason(null);
        ExecutionIssue executionIssue = OTHER;
        boolean completed = false;
        try {
            executionIssue = execute.get();
            if (!NO_ISSUE.equals(executionIssue)) {
                command.getStatus().setFailed(executionIssue);
            } else {
                completed = true;
            }
        } catch (FleetIsCurrentlyInCombatException e) {
            command.getStatus().setFailed(FLEET_IN_COMBAT);
        } catch (Throwable e) {
            System.err.println(e.getMessage());
            command.getStatus().setFailed(executionIssue);
            e.printStackTrace();
        } finally {
            try {
                endCommand.run();
            } catch (RuntimeException e) {
                System.err.println("Failed to finish browser command: " + e.getMessage());
                e.printStackTrace();
                command.getStatus().setFailed(OTHER);
                completed = false;
            }
        }

        CommandStatus status = command.getStatus();
        if (completed) status.setSuccess();
        if (SUCCESS.equals(status.getStatus())) {
            if (command.isFollowingAction()) {
                try {
                    new WaitingThread(command.getFollowingAction(), queue).start();
                } catch (RuntimeException e) {
                    status.setReason("Failed to schedule following action: " + e.getMessage());
                    e.printStackTrace();
                }
            }
            return;
        }

        if (attempt.wasAttempted() || ACTION_OUTCOME_UNKNOWN.equals(executionIssue)) {
            status.failed();
            status.setIssue(ACTION_OUTCOME_UNKNOWN);
            String reason = attempt.wasAttempted()
                    ? "Browser action may have taken effect: " + attempt.action()
                    : "The action processor reported an unknown outcome";
            if (attempt.wasAttempted() && !attempt.action().equals(attempt.latestAction())) {
                reason += "; last attempted action: " + attempt.latestAction();
            }
            status.setReason(reason);
            status.setStatus(CRASHED);
            System.err.println("Command " + command.hash() + " will not be automatically retried: "
                    + status.getReason());
            return;
        }

        status.failed();
        if (status.getFailed() < 2 || (RETRY.equals(status.getIssue()) && status.getFailed() < 4)) {
            queue.pushFailed(command);
        } else {
            status.setStatus(CRASHED);
        }
    }
}
