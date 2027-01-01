package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.TimeoutError;
import org.enoch.common.type.Ship;
import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.action.processor.*;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.consumer.CommandExecution;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.enoch.snark.action.command.status.ExecutionIssue.*;
import static org.enoch.snark.action.command.status.ExecutionStatus.CRASHED;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightFleetActionsTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page game = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
    private BrowserActionSession actions;
    private FleetActions fleets;
    private BrowserActionAttempt attempt;

    @BeforeEach
    void setUp() {
        when(game.context()).thenReturn(context);
        actions = session.gameActions(game, "http://127.0.0.1/game");
        attempt = actions.beginCommand();
        fleets = actions.fleets();
    }

    @Test
    void selectsSpecificShipsAndValidatesSpeedBeforeClick() {
        Locator ship = mock(Locator.class);
        when(game.locator("input[name='transporterSmall']")).thenReturn(ship);
        when(ship.isEnabled()).thenReturn(true);
        ShipsMap selected = fleets.selectShips(ShipsMap.createSingle(Ship.transporterSmall, 5L));
        assertThat(selected.get(Ship.transporterSmall)).isEqualTo(5L);
        verify(ship).fill("5");
        assertThatThrownBy(() -> fleets.setSpeed(55L)).isInstanceOf(IllegalArgumentException.class);
        assertThat(attempt.wasAttempted()).isFalse();
    }

    @Test
    void verifiesSelectedShipInputValues() {
        Locator ship = mock(Locator.class);
        when(game.locator("input[name='transporterSmall']")).thenReturn(ship);
        when(ship.isEnabled()).thenReturn(true, true, false);
        when(ship.inputValue()).thenReturn("5", "3");
        ShipsMap requested = ShipsMap.createSingle(Ship.transporterSmall, 5L);

        assertThat(fleets.hasSelectedShips(requested)).isTrue();
        assertThat(fleets.hasSelectedShips(requested)).isFalse();
        assertThat(fleets.hasSelectedShips(requested)).isFalse();
        assertThat(attempt.wasAttempted()).isFalse();
    }

    @Test
    void advancesFromFleetOneUsingItsHeaderOnly() {
        Locator header = mock(Locator.class);
        Locator continueButton = mock(Locator.class);
        when(game.locator("#fleet1 .planet-header")).thenReturn(header);
        when(game.locator("#continueToFleet2")).thenReturn(continueButton);
        when(continueButton.getAttribute("class")).thenReturn("continue on");

        fleets.next();

        verify(header).click();
        verify(continueButton).click();
        verify(game, never()).locator(".planet-header");
    }

    @Test
    void fillsResourcesOnceAfterReservingFuel() {
        SendCommand command = mock(SendCommand.class);
        ColonyEntity colony = new ColonyEntity();
        colony.type = ColonyType.PLANET;
        colony.metal = 1000L;
        colony.crystal = 1000L;
        colony.deuterium = 1000L;
        when(command.getSource()).thenReturn(colony);
        when(command.getResources()).thenReturn(new Resources(100, 200, 300));
        when(command.getLeaveResources()).thenReturn(new Resources(10, 20, 30));
        Locator consumption = mock(Locator.class);
        Locator metal = mock(Locator.class);
        Locator crystal = mock(Locator.class);
        Locator deuterium = mock(Locator.class);
        when(game.locator("#consumption")).thenReturn(consumption);
        when(consumption.innerText()).thenReturn("20 fuel");
        when(game.locator("#metal")).thenReturn(metal);
        when(game.locator("#crystal")).thenReturn(crystal);
        when(game.locator("#deuterium")).thenReturn(deuterium);

        fleets.setNewResources(command);

        verify(metal).fill("100");
        verify(crystal).fill("200");
        verify(deuterium).fill("300");
        assertThat(attempt.wasAttempted()).isFalse();
    }

    @Test
    void readsLongFleetDurationAndRejectsAnUnreadyValue() {
        Locator duration = mock(Locator.class);
        when(game.locator("#duration")).thenReturn(duration);
        when(duration.innerText()).thenReturn("26:05:04 h", "-");

        assertThat(fleets.parseDurationSeconds()).isEqualTo(93_904L);
        assertThatThrownBy(fleets::parseDurationSeconds).isInstanceOf(IllegalStateException.class);
        assertThat(attempt.wasAttempted()).isFalse();
    }

    @Test
    void disabledDispatchReturnsFailureBeforeAttempt() {
        Locator weak = mock(Locator.class);
        Locator mission = mock(Locator.class);
        Locator send = mock(Locator.class);
        when(game.locator(".status_abbr_noob")).thenReturn(weak);
        when(game.locator("#missionButton3")).thenReturn(mission);
        when(game.locator("#sendFleet[class*='on']")).thenReturn(send);
        doThrow(new TimeoutError("not enabled")).when(send).waitFor(any());
        FleetEntity fleet = new FleetEntity();
        fleet.mission = Mission.TRANSPORT;

        assertThat(fleets.sendFleet(fleet)).isEqualTo(CAN_NOT_SENT);
        assertThat(attempt.wasAttempted()).isFalse();
        verify(send, never()).click();
    }

    @Test
    void clickFailureIsRecordedAsAttempted() {
        Locator weak = mock(Locator.class);
        Locator mission = mock(Locator.class);
        Locator send = mock(Locator.class);
        when(game.locator(".status_abbr_noob")).thenReturn(weak);
        when(game.locator("#missionButton3")).thenReturn(mission);
        when(game.locator("#sendFleet[class*='on']")).thenReturn(send);
        doAnswer(invocation -> {
            assertThat(attempt.action()).isEqualTo("fleet dispatch");
            throw new IllegalStateException("click failed");
        }).when(send).click();
        FleetEntity fleet = new FleetEntity();
        fleet.mission = Mission.TRANSPORT;

        assertThatThrownBy(() -> fleets.sendFleet(fleet)).hasMessage("click failed");
        assertThat(attempt.wasAttempted()).isTrue();
    }

    @Test
    void confirmsColonizationWhenDecisionAppears() {
        Locator weak = mock(Locator.class);
        Locator mission = mock(Locator.class);
        Locator send = mock(Locator.class);
        Locator decision = mock(Locator.class);
        Locator confirm = mock(Locator.class);
        when(game.locator(".status_abbr_noob")).thenReturn(weak);
        when(game.locator("#missionButton7")).thenReturn(mission);
        when(game.locator("#sendFleet[class*='on']")).thenReturn(send);
        when(game.locator("#errorBoxDecision")).thenReturn(decision);
        when(game.locator("#errorBoxDecisionYes")).thenReturn(confirm);
        FleetEntity fleet = new FleetEntity();
        fleet.mission = Mission.COLONIZATION;

        assertThat(fleets.sendFleet(fleet)).isEqualTo(NO_ISSUE);
        var order = inOrder(send, decision, confirm);
        order.verify(send).click();
        order.verify(decision).waitFor(any());
        order.verify(confirm).click();
        assertThat(attempt.wasAttempted()).isTrue();
    }

    @Test
    void postClickFailureInDispatchIsReportedAsUnknownWithoutRetry() {
        actions.endCommand();
        Locator weak = mock(Locator.class);
        Locator mission = mock(Locator.class);
        Locator send = mock(Locator.class);
        when(game.locator(".status_abbr_noob")).thenReturn(weak);
        when(game.locator("#missionButton3")).thenReturn(mission);
        when(game.locator("#sendFleet[class*='on']")).thenReturn(send);
        doThrow(new IllegalStateException("connection lost")).when(send).click();
        FleetEntity fleet = new FleetEntity();
        fleet.mission = Mission.TRANSPORT;
        FleetSendProcessor processor = mock(FleetSendProcessor.class);
        when(processor.execute(any(org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl.class),
                any(FleetActions.class), any(SendCommand.class))).thenAnswer(invocation ->
                invocation.getArgument(1, FleetActions.class).sendFleet(fleet));
        CommandProcessor dispatcher = new CommandProcessor(mock(BuildProcessor.class), mock(OpenPageProcessor.class),
                mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class), mock(EmpireProcessor.class),
                mock(ReadMessageProcessor.class),
                mock(RecallProcessor.class), mock(SendMessageToPlayerProcessor.class),
                mock(UpdateFleetEventsProcessor.class), mock(UpdateResearchProcessor.class), processor,
                mock(UpdateAnomalyStatusProcessor.class), mock(PrepareAnomalyProcessor.class));
        FleetSendCommand command = new FleetSendCommand();
        CommandDeque queue = new CommandDeque();

        CommandExecution.resolve(command, actions, dispatcher, queue);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(queue.peek()).isEmpty();
    }
}
