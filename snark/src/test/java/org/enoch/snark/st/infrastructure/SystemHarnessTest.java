package org.enoch.snark.st.infrastructure;

import com.microsoft.playwright.Playwright;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.ReadMessageCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.processor.OpenPageProcessor;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.command.status.ExecutionStatus;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.Cleaner;
import org.enoch.snark.instance.service.TechnologyService;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.si.module.building.BuildingCost;
import org.enoch.snark.instance.si.module.building.BuildRequest;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.si.module.defense.AlarmSoundPlayer;
import org.enoch.snark.instance.si.module.event.NotificationSoundPlayer;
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
import org.openqa.selenium.chrome.ChromeDriver;
import io.github.bonigarcia.wdm.WebDriverManager;

import java.util.Map;
import java.time.LocalDateTime;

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
        var colony = new CoordinateBuilder("p_1_100_4", colonies)
                .ships("explorer:1,transporterLarge:10").build();
        TechnologyService.getInstance().update(colony, TechnologyService.BUILDING,
                LocalDateTime.now().plusHours(1), Building.metalMine);
        BuildingCost.getInstance().put(new BuildRequest(Building.metalMine, 1), new Resources(1, 2, 3));
        Navigator.setExpeditionMax(7);
        Navigator.setFleetCount(1);
        expressionCache.put("isolation-test", "value");
        var command = new LoadColoniesCommand();
        core.push(command);
        consume(1, command);
        core.push(new ReadMessageCommand());
        assertThat(simulator.getProcessedCommands()).hasSize(1);
        assertThat(queued()).hasSize(1);
    }

    @Test
    @Order(2)
    void nextTestStartsWithCleanState() {
        assertThat(colonies.count()).isZero();
        assertThat(Navigator.getExpeditionFreeSlots()).isZero();
        assertThat(Navigator.getFleetCount()).isZero();
        assertThat(queued()).isEmpty();
        assertThat(simulator.getProcessedCommands()).isEmpty();
        assertThat(simulator.getPendingCommands()).isEmpty();
        assertThat(expressionCache.getSize()).isZero();
        var colony = new CoordinateBuilder("p_1_100_4", colonies).build();
        assertThat(TechnologyService.getInstance().isBlocked(colony, Building.metalMine)).isFalse();
        assertThat(BuildingCost.getInstance().getCosts(new BuildRequest(Building.metalMine, 1)))
                .isEqualTo(Resources.unknown);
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
        consume(1, first);
        assertThat(first.getStatus().getStatus()).isEqualTo(ExecutionStatus.SUCCESS);
        assertThat(first.getStatus().getIssue()).isEqualTo(ExecutionIssue.NO_ISSUE);
        assertThat(queued()).containsExactly(next);
        consume(1, next);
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
    void unsupportedCommandRequiresExplicitAcceptanceWithoutLeavingQueue() {
        var command = new LoadColoniesCommand();
        command.hash("unhandled");
        core.push(command);
        assertThatThrownBy(() -> consume(1))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("LoadColoniesCommand")
                .hasMessageContaining("unhandled");
        assertThat(queued()).containsExactly(command);
        assertThat(simulator.getProcessedCommands()).isEmpty();
        assertThatThrownBy(() -> consume(1, new LoadColoniesCommand())).isInstanceOf(AssertionError.class);
        consume(1, command);
        assertThat(simulator.getProcessedCommands()).containsExactly(command);
    }

    @Test
    void validationUsesEligibleCommandInsteadOfBlockedFleet() {
        Navigator.setFleetMax(0);
        var fleet = new FleetSendCommand();
        fleet.setRunType(org.enoch.snark.instance.si.QueueRunType.CRITICAL);
        var command = new LoadColoniesCommand();
        command.setRunType(org.enoch.snark.instance.si.QueueRunType.NORMAL);
        core.push(fleet);
        core.push(command);
        assertThatThrownBy(() -> consume(1)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("LoadColoniesCommand");
        assertThat(queued()).containsExactlyInAnyOrder(fleet, command);
        consume(1, command);
        assertThat(queued()).containsExactly(fleet);
    }

    @Test
    void followingCommandRequiresItsOwnExplicitAcceptance() {
        var first = new LoadColoniesCommand();
        var next = new ReadMessageCommand();
        first.setNext(next);
        core.push(first);
        consume(1, first);
        assertThatThrownBy(() -> consume(1, first)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("ReadMessageCommand");
        assertThat(queued()).containsExactly(next);
        consume(1, next);
    }

    @Test
    void rejectingCommandPreservesTheOrderWithinItsPriority() {
        var first = new LoadColoniesCommand();
        first.hash("first");
        var second = new LoadColoniesCommand();
        second.hash("second");
        core.push(first);
        core.push(second);

        assertThatThrownBy(() -> consume(1)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("first");
        assertThat(queued()).containsExactly(first, second);
        consume(1, first);
        assertThat(queued()).containsExactly(second);
    }

    @Test
    void delayedCommandsAreNotValidatedBeforeTheyBecomeEligible() {
        var delayed = new ReadMessageCommand();
        var available = new LoadColoniesCommand();
        simulator.getCommandDeque().waiting.put(LocalDateTime.now().plusHours(1), delayed);
        core.push(available);
        consume(1, available);
        assertThat(queued()).containsExactly(delayed);
        assertThatThrownBy(() -> consume(1, delayed)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("No eligible command");
        assertThat(queued()).containsExactly(delayed);
    }

    @Test
    void soundAccessIsBlockedUnlessAlarmIsExplicitlyRecorded() {
        assertThatThrownBy(() -> AlarmSoundPlayer.start("test.wav"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Alarm access");
        assertThatThrownBy(NotificationSoundPlayer::start)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Notification sound");
        var events = recordAlarmEvents();
        AlarmSoundPlayer.start("test.wav");
        AlarmSoundPlayer.stop();
        assertThat(events).containsExactly("start:test.wav", "stop");
    }

    @Test
    void browserConstructionIsBlocked() {
        assertThatThrownBy(() -> new Wd("unused"))
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("Browser access is forbidden");
    }

    @Test
    void directDriverAndBackgroundCleanerAccessAreBlocked() {
        assertThatThrownBy(ChromeDriver::new)
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("ChromeDriver access is forbidden");
        assertThatThrownBy(WebDriverManager::chromedriver)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("WebDriverManager access");
        assertThatThrownBy(Playwright::create)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Playwright access");
        assertThatThrownBy(Cleaner::getInstance)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Cleaner access");
    }

    @Test
    void cleanupClosesGuardsAndResetsRuntimeWhenWorkerDestructionFails() {
        var worker = worker(FailingDestroyThread.class, "failing", "-1", Map.of());
        var module = modules.findByName("test").orElseThrow();
        module.name = "previous";
        modules.saveAndFlush(module);
        var nextWorker = worker(TrackingDestroyThread.class, "tracking", "-1", Map.of());
        Navigator.setFleetCount(3);

        assertThatThrownBy(this::cleanUp)
                .hasMessageContaining("worker destruction failed");
        assertThat(worker.attempts).isEqualTo(1);
        assertThat(nextWorker.attempts).isEqualTo(1);
        assertThat(Navigator.getFleetCount()).isZero();
        assertThat(core.isDequeReady()).isFalse();
        try (var guard = mockStatic(AlarmSoundPlayer.class)) {
            AlarmSoundPlayer.stop();
            guard.verify(AlarmSoundPlayer::stop);
        }
    }

    @Test
    void partialSetupCanBeCleanedUpWhenGuardRegistrationFails() {
        cleanUp();
        try (var existingGuard = mockStatic(Cleaner.class)) {
            assertThatThrownBy(this::resetEnvironment)
                    .isInstanceOf(org.mockito.exceptions.base.MockitoException.class)
                    .hasMessageContaining("static mocking is already registered");
            cleanUp();
        }
        try (var driverGuard = mockStatic(WebDriverManager.class);
             var browser = mockConstruction(Wd.class)) {
            assertThat(driverGuard).isNotNull();
            assertThat(browser.constructed()).isEmpty();
        }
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

    public static class FailingDestroyThread extends ProbeThread {
        int attempts;

        @Override
        public void destroy() {
            attempts++;
            throw new IllegalStateException("worker destruction failed");
        }
    }

    public static class TrackingDestroyThread extends ProbeThread {
        int attempts;

        @Override
        public void destroy() {
            attempts++;
            super.destroy();
        }
    }
}
