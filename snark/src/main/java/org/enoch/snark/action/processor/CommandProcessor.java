package org.enoch.snark.action.processor;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.NotImplementedException;
import org.enoch.snark.action.command.*;
import org.enoch.snark.action.command.status.CommandStatus;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserReadSession;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import static org.enoch.snark.action.command.status.ExecutionStatus.IN_PROGRESS;

@Component
@Scope("prototype")
@RequiredArgsConstructor
public class CommandProcessor {

    private final BuildProcessor buildProcessor;
    private final OpenPageProcessor openPageProcessor;
    private final GalaxyAnalyzeProcessor galaxyAnalyzeProcessor;
    private final LoadColoniesProcessor loadColoniesProcessor;
    private final ReadMessageProcessor readMessageProcessor;
    private final RecallProcessor recallProcessor;
    private final SendMessageToPlayerProcessor sendMessageToPlayerProcessor;
    private final UpdateFleetEventsProcessor updateFleetEventsProcessor;
    private final UpdateResearchProcessor updateResearchProcessor;
    private final FleetSendProcessor fleetSendProcessor;

    @Transactional
    public ExecutionIssue execute(Wd wd, AbstractCommand abstractCommand) {
        CommandStatus status = abstractCommand.getStatus();
        status.setStatus(IN_PROGRESS);
        // Dispatch is centralized here so each command type is handled by one processor.
        return switch (abstractCommand) {
            case OpenPageCommand open -> openPageProcessor.execute(wd, open);
            case BuildCommand build -> buildProcessor.execute(wd, build);
            case GalaxyAnalyzeCommand galaxyAnalyze -> galaxyAnalyzeProcessor.execute(wd, galaxyAnalyze);
            case LoadColoniesCommand loadColonies -> loadColoniesProcessor.execute(wd, loadColonies);
            case ReadMessageCommand readMessage -> readMessageProcessor.execute(wd);
            case RecallCommand readMessage -> recallProcessor.execute(wd, readMessage);
            case SendMessageToPlayerCommand command -> sendMessageToPlayerProcessor.execute(wd, command);
            case UpdateFleetEventsCommand command -> updateFleetEventsProcessor.execute(wd, command);
            case UpdateResearchCommand command -> updateResearchProcessor.execute(wd, command);
            case SendCommand command -> fleetSendProcessor.execute(wd, command);
            default -> throw new NotImplementedException("Missing processor for "+abstractCommand.getClass().getSimpleName());
        };

//        status.setStatus();
    }

    @Transactional
    public ExecutionIssue execute(BrowserReadSession session, AbstractCommand command) {
        command.getStatus().setStatus(IN_PROGRESS);
        return switch (command) {
            case OpenPageCommand open -> openPageProcessor.execute(session.url(), open);
            case LoadColoniesCommand load -> loadColoniesProcessor.execute(session.colonies(), load);
            case UpdateResearchCommand research -> updateResearchProcessor.execute(session.url(), research);
            case UpdateFleetEventsCommand events -> updateFleetEventsProcessor.execute(session.url(), session.eventFleets(), events);
            case ReadMessageCommand messages -> readMessageProcessor.execute(session.url(), session.messageReader());
            case BuildCommand build -> {
                if (!(session instanceof BrowserActionSession actions)) {
                    throw new UnsupportedOperationException("Build command requires an action-capable browser session");
                }
                actions.requireActiveCommand();
                yield buildProcessor.execute(actions.url(), actions.technologies(), build);
            }
            case SendMessageToPlayerCommand message -> {
                if (!(session instanceof BrowserActionSession actions)) {
                    throw new UnsupportedOperationException("Message command requires an action-capable browser session");
                }
                actions.requireActiveCommand();
                yield sendMessageToPlayerProcessor.execute(actions.messages(), message);
            }
            case SendCommand fleet -> {
                if (!(session instanceof BrowserActionSession actions)) {
                    throw new UnsupportedOperationException("Fleet command requires an action-capable browser session");
                }
                actions.requireActiveCommand();
                yield fleetSendProcessor.execute(actions.url(), actions.fleets(), fleet);
            }
            case RecallCommand recall -> {
                if (!(session instanceof BrowserActionSession actions)) {
                    throw new UnsupportedOperationException("Recall command requires an action-capable browser session");
                }
                actions.requireActiveCommand();
                yield recallProcessor.execute(actions.url(), actions.recalls(), actions.eventFleets(), recall);
            }
            case GalaxyAnalyzeCommand galaxy -> {
                if (!(session instanceof BrowserActionSession actions)) {
                    throw new UnsupportedOperationException("Galaxy command requires an action-capable browser session");
                }
                actions.requireActiveCommand();
                yield galaxyAnalyzeProcessor.execute(actions.url(), actions.galaxy(), galaxy);
            }
            default -> throw new UnsupportedOperationException(
                    "Command is not implemented for this browser session: " + command.getClass().getSimpleName());
        };
    }
}
