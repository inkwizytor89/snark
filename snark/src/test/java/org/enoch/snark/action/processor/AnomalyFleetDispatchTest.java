package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.AnomalyFleetSendCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.service.AnomalyWorkflowStore;
import org.enoch.snark.instance.si.module.anomaly.AnomalyFleetFactory;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AnomalyFleetDispatchTest {
    private final FleetSendProcessor fleet = mock(FleetSendProcessor.class);
    private final CommandProcessor dispatcher = new CommandProcessor(mock(BuildProcessor.class),
            mock(OpenPageProcessor.class), mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class),
            mock(EmpireProcessor.class), mock(ReadMessageProcessor.class), mock(RecallProcessor.class),
            mock(SendMessageToPlayerProcessor.class), mock(UpdateFleetEventsProcessor.class),
            mock(UpdateResearchProcessor.class), fleet, mock(UpdateAnomalyStatusProcessor.class),
            mock(PrepareAnomalyProcessor.class));
    private final BrowserActionSession session = mock(BrowserActionSession.class);
    private final GIUrl url = mock(GIUrl.class);
    private final AnomalyReader reader = mock(AnomalyReader.class);
    private final FleetActions actions = mock(FleetActions.class);
    private final AnomalyFleetSendCommand command = command();

    @Test
    void preflightsMissionBeforeUsingExistingFleetProcessor() {
        when(session.url()).thenReturn(url);
        when(session.anomalies()).thenReturn(reader);
        when(session.fleets()).thenReturn(actions);
        when(fleet.execute(url, actions, command)).thenReturn(ExecutionIssue.NO_ISSUE);

        assertThat(dispatcher.execute(session, command)).isEqualTo(ExecutionIssue.NO_ISSUE);
        var order = inOrder(url, reader, fleet);
        order.verify(url).openOrion(command.getSource(), GIUrl.OrionTab.MISSIONS);
        order.verify(reader).requireUndispatchedMission(command.getSource(), "42", command.getTarget().getPlanet());
        order.verify(fleet).execute(url, actions, command);
    }

    @Test
    void rejectedPreflightNeverRunsFleetProcessor() {
        when(session.url()).thenReturn(url);
        when(session.anomalies()).thenReturn(reader);
        doThrow(new IllegalStateException("Mission already has a fleet"))
                .when(reader).requireUndispatchedMission(any(), anyString(), any());

        assertThatThrownBy(() -> dispatcher.execute(session, command))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(fleet);
    }

    private static AnomalyFleetSendCommand command() {
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        source.galaxy = 1;
        source.system = 2;
        source.position = 3;
        return AnomalyFleetFactory.create(source,
                new AnomalyWorkflowStore.Workflow("READY", 12, "explorer:1", "42", 4, 155, 15, 1L));
    }
}
