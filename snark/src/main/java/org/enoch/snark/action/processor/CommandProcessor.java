package org.enoch.snark.action.processor;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.*;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserReadSession;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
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
    private final EmpireProcessor empireProcessor;
    private final ReadMessageProcessor readMessageProcessor;
    private final RecallProcessor recallProcessor;
    private final SendMessageToPlayerProcessor sendMessageToPlayerProcessor;
    private final UpdateFleetEventsProcessor updateFleetEventsProcessor;
    private final UpdateResearchProcessor updateResearchProcessor;
    private final FleetSendProcessor fleetSendProcessor;
    private final UpdateAnomalyStatusProcessor updateAnomalyStatusProcessor;
    private final PrepareAnomalyProcessor prepareAnomalyProcessor;

    @Transactional
    public ExecutionIssue execute(BrowserReadSession session, AbstractCommand command) {
        command.getStatus().setStatus(IN_PROGRESS);
        return switch (command) {
            case OpenPageCommand open -> openPageProcessor.execute(session.url(), open);
            case LoadColoniesCommand load -> loadColoniesProcessor.execute(session.colonies(), load);
            case EmpireLoadCommand empire -> empireProcessor.execute(session.empire(), empire);
            case UpdateResearchCommand research -> updateResearchProcessor.execute(session.url(), research);
            case UpdateFleetEventsCommand events -> updateFleetEventsProcessor.execute(session.url(), session.eventFleets(), events);
            case UpdateAnomalyStatusCommand anomaly -> updateAnomalyStatusProcessor.execute(session.url(), session.anomalies(), anomaly);
            case ReadMessageCommand messages -> readMessageProcessor.execute(session.url(), session.messageReader());
            case PrepareAnomalyCommand anomaly -> {
                if (!(session instanceof BrowserActionSession actions)) {
                    throw new UnsupportedOperationException("Anomaly command requires an action-capable browser session");
                }
                actions.requireActiveCommand();
                yield prepareAnomalyProcessor.execute(actions.url(), actions.anomalies(), actions.anomalyActions(), anomaly);
            }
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
                if (fleet instanceof AnomalyFleetSendCommand anomaly) {
                    if (anomaly.getMission() != Mission.ANOMALY
                            || anomaly.getSource() == null || anomaly.getTarget() == null) {
                        throw new IllegalArgumentException("Invalid anomaly fleet command");
                    }
                    actions.url().openOrion(anomaly.getSource(), GIUrl.OrionTab.MISSIONS);
                    actions.anomalies().requireUndispatchedMission(anomaly.getSource(),
                            anomaly.getAnomalyMissionId(), anomaly.getTarget().getPlanet());
                }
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
