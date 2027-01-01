package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.PrepareAnomalyCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.service.AnomalyState;
import org.enoch.snark.instance.service.AnomalyWorkflowStore;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyActions;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyReader;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyStatus;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PrepareAnomalyProcessorTest {
    private final AnomalyState state = new AnomalyState();
    private final AnomalyWorkflowStore workflows = mock(AnomalyWorkflowStore.class);
    private final GIUrl url = mock(GIUrl.class);
    private final AnomalyReader reader = mock(AnomalyReader.class);
    private final AnomalyActions actions = mock(AnomalyActions.class);
    private final ColonyEntity source = source();
    private final PrepareAnomalyCommand command = new PrepareAnomalyCommand(source, "explorer:1", 1L);
    private final PrepareAnomalyProcessor processor = new PrepareAnomalyProcessor(state, workflows);

    @Test
    void persistsIntentBeforeScanningAndRecordsTheIdentifiedMission() {
        var discovery = new AnomalyDiscovery("42", new Planet(4, 155, 15));
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(1, 4));
        when(actions.scanAndDiscover(source, url)).thenReturn(discovery);

        assertThat(processor.execute(url, reader, actions, command)).isEqualTo(ExecutionIssue.NO_ISSUE);

        var order = inOrder(url, reader, workflows, actions);
        order.verify(url).openOrion(source, GIUrl.OrionTab.MISSIONS);
        order.verify(reader).readStatus(source);
        order.verify(workflows).begin(12, "explorer:1", 1L);
        order.verify(actions).scanAndDiscover(source, url);
        order.verify(workflows).discovered(12, "explorer:1", 1L, discovery);
        assertThat(command.getMissionId()).isEqualTo("42");
        assertThat(state.snapshot()).isNull();
    }

    @Test
    void fullSlotsDoNotScanOrPersistIntent() {
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(4, 4));
        assertThat(processor.execute(url, reader, actions, command)).isEqualTo(ExecutionIssue.CONDITION_WONT_FIT);
        verifyNoInteractions(workflows, actions);
        assertThat(state.snapshot().status().hasFreeSlot()).isFalse();
    }

    @Test
    void failedOrRejectedScanLeavesTheDurableIntentUnresolved() {
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4));
        when(actions.scanAndDiscover(source, url)).thenThrow(new IllegalStateException("unknown outcome"));
        when(actions.wasActionAttempted()).thenReturn(true);
        assertThatThrownBy(() -> processor.execute(url, reader, actions, command))
                .isInstanceOf(IllegalStateException.class);
        verify(workflows).begin(12, "explorer:1", 1L);
        verify(workflows, never()).cancelBeforeScan(anyInt(), anyString(), anyLong());
        verify(workflows, never()).discovered(anyInt(), anyString(), anyLong(), any());
        assertThat(state.snapshot()).isNull();
    }

    @Test
    void failureBeforeAnyActionCancelsTheScanReservation() {
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4));
        when(actions.scanAndDiscover(source, url)).thenThrow(new IllegalStateException("scanner unavailable"));

        assertThatThrownBy(() -> processor.execute(url, reader, actions, command))
                .isInstanceOf(IllegalStateException.class).hasMessage("scanner unavailable");

        var order = inOrder(workflows, actions);
        order.verify(workflows).begin(12, "explorer:1", 1L);
        order.verify(actions).scanAndDiscover(source, url);
        order.verify(actions).wasActionAttempted();
        order.verify(workflows).cancelBeforeScan(12, "explorer:1", 1L);
        verify(workflows, never()).discovered(anyInt(), anyString(), anyLong(), any());
        assertThat(state.snapshot()).isNull();
    }

    @Test
    void failedCancellationIsReportedAlongsideTheOriginalFailure() {
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4));
        when(actions.scanAndDiscover(source, url)).thenThrow(new IllegalStateException("scanner unavailable"));
        doThrow(new IllegalStateException("database unavailable"))
                .when(workflows).cancelBeforeScan(12, "explorer:1", 1L);

        assertThatThrownBy(() -> processor.execute(url, reader, actions, command))
                .hasMessage("scanner unavailable")
                .hasSuppressedException(new IllegalStateException("database unavailable"));
    }

    @Test
    void failureRecordingDiscoveryNeverCancelsTheReservation() {
        when(reader.readStatus(source)).thenReturn(new AnomalyStatus(0, 4));
        var discovery = new AnomalyDiscovery("42", new Planet(4, 155, 15));
        when(actions.scanAndDiscover(source, url)).thenReturn(discovery);
        doThrow(new IllegalStateException("database unavailable"))
                .when(workflows).discovered(12, "explorer:1", 1L, discovery);

        assertThatThrownBy(() -> processor.execute(url, reader, actions, command))
                .hasMessage("database unavailable");
        verify(workflows, never()).cancelBeforeScan(anyInt(), anyString(), anyLong());
    }

    @Test
    void invalidShipsNeverStartBrowserWork() {
        for (String ships : new String[]{"bad", "explorer:1:2", "explorer:1,explorer:2",
                "explorer:all", "solarSatellite:1"}) {
            var invalid = new PrepareAnomalyCommand(source, ships, 1L);
            assertThatThrownBy(() -> processor.execute(url, reader, actions, invalid))
                    .as(ships).isInstanceOf(IllegalArgumentException.class);
        }
        verifyNoInteractions(url, reader, workflows, actions);
    }

    private static ColonyEntity source() {
        ColonyEntity source = new ColonyEntity();
        source.cp = 12;
        return source;
    }
}
