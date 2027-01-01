package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.action.command.AnomalyFleetSendCommand;
import org.enoch.snark.action.command.FollowingAction;
import org.enoch.snark.action.command.status.CommandStatus;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.action.condition.HasFleetSlotsCondition;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.to.FleetContext;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.ConditionChecker;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.ShipService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.consumer.CommandExecution;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.common.type.Ship.espionageProbe;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;
import static org.enoch.snark.action.command.status.ExecutionIssue.*;
import static org.enoch.snark.action.command.status.ExecutionStatus.*;
import static org.enoch.snark.instance.si.module.consumer.gi.types.Mission.TRANSPORT;
import static org.enoch.snark.instance.si.module.consumer.gi.types.Mission.ANOMALY;
import static org.enoch.snark.action.command.FollowingAction.DELAY_TO_FLEET_BACK;
import static org.enoch.snark.action.command.FollowingAction.DELAY_TO_FLEET_THERE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FleetSendProcessorOutcomeTest {
    @Test
    void anomalyDispatchRemainsUnknownWithoutPersistingAnUnconfirmedFleet() {
        for (ExecutionIssue result : List.of(NO_ISSUE, CAN_NOT_SENT, TO_WEAK_PLAYER, TO_STRONG_PLAYER)) {
            for (boolean cleanupFails : List.of(false, true)) {
                assertAnomalyDispatchUnknown(result, cleanupFails);
            }
        }
    }

    private static void assertAnomalyDispatchUnknown(ExecutionIssue result, boolean cleanupFails) {
        FleetRepository fleets = mock(FleetRepository.class);
        TargetRepository targets = mock(TargetRepository.class);
        PlayerRepository players = mock(PlayerRepository.class);
        ShipService shipService = mock(ShipService.class);
        FleetSendProcessor processor = new FleetSendProcessor(mock(ConditionChecker.class),
                targets, players, fleets,
                mock(ColonyRepository.class), shipService, mock(Core.class));
        GIUrl url = mock(GIUrl.class);
        FleetActions actions = mock(FleetActions.class);
        ColonyEntity source = new ColonyEntity();
        source.galaxy = 1;
        source.system = 1;
        source.position = 1;
        source.type = ColonyType.PLANET;
        PlanetData target = mock(PlanetData.class);
        when(target.getPlanet()).thenReturn(new Planet(1, 2, 3));
        AnomalyFleetSendCommand command = mock(AnomalyFleetSendCommand.class);
        CommandStatus status = new CommandStatus(NEW, NO_ISSUE, null, 0);
        when(command.getStatus()).thenReturn(status);
        when(command.getSource()).thenReturn(source);
        when(command.getTarget()).thenReturn(target);
        when(command.getMission()).thenReturn(ANOMALY);
        when(command.getConditions()).thenReturn(List.of());
        ShipsMap requested = ShipsMap.createSingle(espionageProbe, 1L);
        when(command.getShipsMap()).thenReturn(requested);
        when(command.createFleetContext()).thenReturn(mock(FleetContext.class));
        when(shipService.fromExpressionToValues(any(), any(FleetContext.class)))
                .thenReturn(requested);
        when(actions.selectShips(any())).thenReturn(requested);
        when(actions.hasSelectedShips(any())).thenReturn(true);
        when(actions.parseDurationSeconds()).thenReturn(10L);
        when(actions.parseFleetVisited()).thenReturn(LocalDateTime.now().plusMinutes(1));
        when(actions.parseFleetBack()).thenReturn(LocalDateTime.now().plusMinutes(2));
        BrowserActionAttempt attempt = new BrowserActionAttempt();
        when(actions.sendFleet(any())).thenAnswer(invocation -> {
            attempt.mark("fleet dispatch");
            return result;
        });
        CommandDeque queue = new CommandDeque();
        Navigator navigator = mock(Navigator.class);
        try (var navigators = mockStatic(Navigator.class);
             var sleep = mockStatic(SleepUtil.class)) {
            navigators.when(Navigator::getInstance).thenReturn(navigator);
            CommandExecution.resolve(command, attempt, () -> processor.execute(url, actions, command), () -> {
                assertThat(status.getStatus()).isEqualTo(FAILED);
                if (cleanupFails) throw new IllegalStateException("cleanup failed");
            }, queue);
        }

        verify(fleets, never()).save(any());
        verifyNoInteractions(navigator);
        verifyNoInteractions(targets, players);
        verify(url, never()).openGalaxy(any(), any());
        assertThat(status.getStatus()).isEqualTo(CRASHED);
        assertThat(status.getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(queue.isEmpty()).isTrue();
    }

    @Test
    void anomalyDispatchWithUnsatisfiedConditionsIsNotSuccessful() {
        ConditionChecker conditions = mock(ConditionChecker.class);
        when(conditions.check(anyList(), any())).thenReturn(new HasFleetSlotsCondition(1));
        FleetRepository fleets = mock(FleetRepository.class);
        FleetSendProcessor processor = new FleetSendProcessor(conditions, mock(TargetRepository.class),
                mock(PlayerRepository.class), fleets, mock(ColonyRepository.class), mock(ShipService.class),
                mock(Core.class));
        GIUrl url = mock(GIUrl.class);
        FleetActions actions = mock(FleetActions.class);
        AnomalyFleetSendCommand command = mock(AnomalyFleetSendCommand.class);
        CommandStatus status = new CommandStatus(NEW, NO_ISSUE, null, 0);
        when(command.getStatus()).thenReturn(status);
        when(command.getSource()).thenReturn(new ColonyEntity());
        PlanetData target = mock(PlanetData.class);
        when(target.getPlanet()).thenReturn(new Planet(1, 2, 3));
        when(command.getTarget()).thenReturn(target);
        when(command.getConditions()).thenReturn(List.of());

        assertThat(processor.execute(url, actions, command)).isEqualTo(CONDITION_WONT_FIT);
        assertThat(status.getStatus()).isEqualTo(FAILED);
        assertThat(status.getIssue()).isEqualTo(CONDITION_WONT_FIT);
        verifyNoInteractions(actions, fleets);
    }

    @Test
    void anomalyDispatchRejectsReducedOrMismatchedShipsBeforeContinuing() {
        for (String mismatch : List.of("available", "selected", "browser")) {
            ShipService shipService = mock(ShipService.class);
            FleetRepository fleets = mock(FleetRepository.class);
            FleetSendProcessor processor = new FleetSendProcessor(mock(ConditionChecker.class),
                    mock(TargetRepository.class), mock(PlayerRepository.class), fleets,
                    mock(ColonyRepository.class), shipService, mock(Core.class));
            GIUrl url = mock(GIUrl.class);
            FleetActions actions = mock(FleetActions.class);
            AnomalyFleetSendCommand command = mock(AnomalyFleetSendCommand.class);
            CommandStatus status = new CommandStatus(NEW, NO_ISSUE, null, 0);
            when(command.getStatus()).thenReturn(status);
            when(command.getSource()).thenReturn(new ColonyEntity());
            PlanetData target = mock(PlanetData.class);
            when(target.getPlanet()).thenReturn(new Planet(1, 2, 3));
            when(command.getTarget()).thenReturn(target);
            when(command.getConditions()).thenReturn(List.of());
            ShipsMap requested = ShipsMap.createSingle(espionageProbe, 2L);
            ShipsMap reduced = ShipsMap.createSingle(espionageProbe, 1L);
            when(command.getShipsMap()).thenReturn(requested);
            when(command.createFleetContext()).thenReturn(mock(FleetContext.class));
            when(shipService.fromExpressionToValues(any(), any(FleetContext.class)))
                    .thenReturn(mismatch.equals("available") ? reduced : requested);
            when(actions.selectShips(any())).thenReturn(mismatch.equals("selected") ? reduced : requested);
            when(actions.hasSelectedShips(any())).thenReturn(!mismatch.equals("browser"));

            assertThat(processor.execute(url, actions, command)).isEqualTo(CONDITION_WONT_FIT);
            assertThat(status.getStatus()).isEqualTo(FAILED);
            assertThat(status.getReason()).contains("anomaly ships");
            verify(actions, never()).next();
            verify(actions, never()).sendFleet(any());
            verify(fleets, never()).save(any());
            if (mismatch.equals("available")) verify(actions, never()).selectShips(any());
        }
    }

    @Test
    void successfulDispatchStillPersistsAndRefreshesColony() {
        FleetRepository fleets = mock(FleetRepository.class);
        ColonyRepository colonies = mock(ColonyRepository.class);
        FleetSendProcessor processor = new FleetSendProcessor(mock(ConditionChecker.class),
                mock(TargetRepository.class), mock(PlayerRepository.class), fleets,
                colonies, mock(ShipService.class), mock(Core.class));
        GIUrl url = mock(GIUrl.class);
        FleetActions reader = mock(FleetActions.class);
        ColonyEntity source = new ColonyEntity();
        source.galaxy = 1;
        source.system = 1;
        source.position = 1;
        source.type = ColonyType.PLANET;
        PlanetData target = mock(PlanetData.class);
        when(target.getPlanet()).thenReturn(new Planet(1, 2, 3, ColonyType.PLANET));
        SendCommand command = mock(SendCommand.class);
        CommandStatus status = new CommandStatus(NEW, NO_ISSUE, null, 0);
        when(command.getStatus()).thenReturn(status);
        when(command.getSource()).thenReturn(source);
        when(command.getTarget()).thenReturn(target);
        when(command.getMission()).thenReturn(TRANSPORT);
        when(command.getConditions()).thenReturn(List.of());
        when(command.getShipsMap()).thenReturn(ShipsMap.ALL_SHIPS);
        FollowingAction following = mock(FollowingAction.class);
        when(command.getFollowingAction()).thenReturn(following);
        when(command.isRequiredAction(DELAY_TO_FLEET_THERE)).thenReturn(true);
        when(command.isRequiredAction(DELAY_TO_FLEET_BACK)).thenReturn(true);
        when(url.openSendFleetView(source, target.getPlanet(), TRANSPORT)).thenReturn(source);
        when(url.openComponent(FLEETDISPATCH, source)).thenReturn(source);
        ShipsMap selected = ShipsMap.createSingle(espionageProbe, 1L);
        Navigator navigator = mock(Navigator.class);

        when(reader.selectShips(any())).thenReturn(selected);
        when(reader.parseDurationSeconds()).thenReturn(93_600L);
        when(reader.parseFleetVisited()).thenReturn(LocalDateTime.now().plusMinutes(1));
        when(reader.parseFleetBack()).thenReturn(LocalDateTime.now().plusMinutes(2));
        when(reader.sendFleet(any())).thenReturn(NO_ISSUE);
        try (var navigators = mockStatic(Navigator.class);
             var sleep = mockStatic(SleepUtil.class)) {
            navigators.when(Navigator::getInstance).thenReturn(navigator);

            assertThat(processor.execute(url, reader, command)).isEqualTo(NO_ISSUE);
            assertThat(status.getStatus()).isEqualTo(SUCCESS);
            verify(fleets).save(any());
            verify(navigator).add(any(org.enoch.snark.db.entity.FleetEntity.class));
            verify(reader, never()).hasSelectedShips(any());
            verify(url).openComponent(FLEETDISPATCH, source);
            verify(colonies, times(2)).save(source);
            verify(following).setSecondsToDelay(93_603L);
            verify(following).setSecondsToDelay(187_206L);
        }
    }

    @Test
    void rejectedDispatchDoesNotPersistFleetOrUpdateNavigator() {
        for (ExecutionIssue rejection : List.of(CAN_NOT_SENT, TO_WEAK_PLAYER, TO_STRONG_PLAYER)) {
            FleetRepository fleets = mock(FleetRepository.class);
            TargetRepository targets = mock(TargetRepository.class);
            PlayerRepository players = mock(PlayerRepository.class);
            ColonyRepository colonies = mock(ColonyRepository.class);
            FleetSendProcessor processor = new FleetSendProcessor(mock(ConditionChecker.class), targets,
                    players, fleets, colonies, mock(ShipService.class), mock(Core.class));
            GIUrl url = mock(GIUrl.class);
            FleetActions reader = mock(FleetActions.class);
            ColonyEntity source = new ColonyEntity();
            source.galaxy = 1;
            source.system = 1;
            source.position = 1;
            source.type = ColonyType.PLANET;
            Planet target = new Planet(1, 2, 3, ColonyType.PLANET);
            PlanetData targetData = mock(PlanetData.class);
            when(targetData.getPlanet()).thenReturn(target);
            SendCommand command = mock(SendCommand.class);
            CommandStatus status = new CommandStatus(NEW, NO_ISSUE, null, 0);
            when(command.getStatus()).thenReturn(status);
            when(command.getSource()).thenReturn(source);
            when(command.getTarget()).thenReturn(targetData);
            when(command.getMission()).thenReturn(TRANSPORT);
            when(command.getConditions()).thenReturn(List.of());
            when(command.getShipsMap()).thenReturn(ShipsMap.ALL_SHIPS);
            TargetEntity targetEntity = new TargetEntity();
            targetEntity.player = new PlayerEntity();
            when(targets.byPlanet(target)).thenReturn(targetEntity);
            ShipsMap selected = ShipsMap.createSingle(espionageProbe, 1L);
            Navigator navigator = mock(Navigator.class);

            when(reader.selectShips(any())).thenReturn(selected);
            when(reader.parseDurationSeconds()).thenReturn(10L);
            when(reader.parseFleetVisited()).thenReturn(LocalDateTime.now().plusMinutes(1));
            when(reader.parseFleetBack()).thenReturn(LocalDateTime.now().plusMinutes(2));
            when(reader.sendFleet(any())).thenReturn(rejection);
            try (var navigators = mockStatic(Navigator.class)) {
                navigators.when(Navigator::getInstance).thenReturn(navigator);

                assertThat(processor.execute(url, reader, command)).isEqualTo(rejection);
                assertThat(status.getStatus()).isEqualTo(FAILED);
                assertThat(status.getIssue()).isEqualTo(rejection);
                verify(fleets, never()).save(any());
                verifyNoInteractions(navigator);
                verify(url, never()).openComponent(any(), any());
            }
        }
    }
}
