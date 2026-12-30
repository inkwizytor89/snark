package org.enoch.snark.st.infrastructure;

import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.ReadMessageCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.processor.OpenPageProcessor;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.ThreadIterationDriver;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.enoch.snark.st.support.CoordinateBuilder;
import org.enoch.snark.st.support.ThreadSystemTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;
import static org.mockito.Mockito.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SystemHarnessTest extends ThreadSystemTest {
    @Autowired OpenPageProcessor openPageProcessor;
    @Test
    @Order(1)
    void leavesCommittedAndRuntimeStateBehind() {
        new CoordinateBuilder("p_1_100_4", colonies)
                .ships("explorer:1,transporterLarge:10").build();
        Navigator.setExpeditionMax(7);
        core.push(new LoadColoniesCommand());
        consume(1);
        core.push(new ReadMessageCommand());
        assertThat(simulator.getProcessedCommands()).hasSize(1);
        assertThat(queued()).hasSize(1);
    }

    @Test
    @Order(2)
    void nextTestStartsWithCleanState() {
        assertThat(colonies.count()).isZero();
        assertThat(Navigator.getExpeditionFreeSlots()).isZero();
        assertThat(queued()).isEmpty();
        assertThat(simulator.getProcessedCommands()).isEmpty();
        assertThat(core.isDequeReady()).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"success\" = TRUE AND \"version\" IS NOT NULL",
                Integer.class)).isEqualTo(8);
    }

    @Test
    void simulatorRecordsSuccessAndEnqueuesFollowingAction() {
        LoadColoniesCommand first = new LoadColoniesCommand();
        ReadMessageCommand next = new ReadMessageCommand();
        first.setNext(next);
        core.push(first);
        assertThat(queued()).containsExactly(first);
        consume(1);
        assertThat(first.getStatus().getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        assertThat(first.getStatus().getIssue()).isEqualTo(ExecutionIssue.NO_ISSUE);
        assertThat(queued()).containsExactly(next);
        consume(1);
        assertThat(simulator.getProcessedCommands()).containsExactly(first, next);
        assertThat(simulator.getCommandDeque().isEmpty()).isTrue();
    }

    @Test
    void simulatorReportsBlockedCommandsWithoutSpinning() {
        Navigator.setFleetMax(0);
        core.push(new FleetSendCommand());
        assertThatThrownBy(() -> consume(1)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("No eligible command");
        assertThat(queued()).hasSize(1);
    }

    @Test
    void browserConstructionIsBlocked() {
        assertThatThrownBy(() -> new Wd("unused"))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("Browser access is forbidden");
    }

    @Test
    void processorPersistsControlledBrowserResult() {
        var stored = new CoordinateBuilder("p_1_100_4", colonies).build();
        var result = colonies.findById(stored.id).orElseThrow();
        result.metal = 1234L;
        Wd driver = mock(Wd.class);
        GIUrl page = mock(GIUrl.class);
        when(driver.url()).thenReturn(page);
        when(page.openComponent(FLEETDISPATCH, stored)).thenReturn(result);

        assertThat(openPageProcessor.execute(driver, new OpenPageCommand(FLEETDISPATCH, stored)))
                .isEqualTo(ExecutionIssue.NO_ISSUE);
        assertThat(colonies.findById(stored.id).orElseThrow().metal).isEqualTo(1234L);
        verify(page).openComponent(FLEETDISPATCH, stored);
        verify(driver).url();
        verifyNoMoreInteractions(page, driver);
    }

    @Test
    void sharedIterationInitializesOnceAndReportsErrors() {
        ProbeThread probe = worker(ProbeThread.class, "probe", "-1", Map.of());
        assertThat(probe.starts).isEqualTo(1);
        step(probe);
        step(probe);
        assertThat(probe.starts).isEqualTo(1);
        assertThat(probe.steps).isEqualTo(2);
        probe.fail = true;
        assertThatThrownBy(() -> ThreadIterationDriver.execute(probe))
                .isInstanceOf(IllegalStateException.class).hasMessage("probe failure");
    }

    @Test
    void blockedIterationDoesNotCallWorker() {
        ProbeThread probe = worker(ProbeThread.class, "probe", "-1", Map.of());
        org.springframework.test.util.ReflectionTestUtils.setField(core, "isDequeReady", false);
        core.push(new LoadColoniesCommand());
        assertThat(ThreadIterationDriver.execute(probe)).isFalse();
        assertThat(probe.steps).isZero();
    }

    @Test
    void productionLoopUsesSameIterationAndStartsOnce() {
        var module = new org.enoch.snark.db.entity.ModuleEntity("probe");
        var entity = new org.enoch.snark.db.entity.ThreadEntity("probe", module, "probe");
        entity.pause = "0S";
        ProbeThread probe = (ProbeThread) factory.create(ProbeThread.class, entity);
        probe.stopAfterStep = true;
        try {
            probe.run();
            assertThat(probe.starts).isEqualTo(1);
            assertThat(probe.steps).isEqualTo(1);
        } finally {
            factory.destroy(probe);
        }
    }

    public static class ProbeThread extends AbstractThread {
        int starts;
        int steps;
        boolean fail;
        boolean stopAfterStep;

        @Override
        protected void onStart() {
            starts++;
        }

        @Override
        protected void onStep() {
            if (fail) {
                throw new IllegalStateException("probe failure");
            }
            steps++;
            if (stopAfterStep) {
                destroy();
            }
        }

        @Override
        public ThreadDefinition threadConfiguration(String thread, String module) {
            throw new UnsupportedOperationException();
        }
    }
}
