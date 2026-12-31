package org.enoch.snark.action.processor;

import org.enoch.snark.action.command.SendCommand;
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
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.ConditionChecker;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.ShipService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.SendFleetGIR;
import org.enoch.snark.instance.si.module.consumer.gi.Wd;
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
import static org.enoch.snark.action.command.FollowingAction.DELAY_TO_FLEET_BACK;
import static org.enoch.snark.action.command.FollowingAction.DELAY_TO_FLEET_THERE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FleetSendProcessorOutcomeTest {
    @Test
    void successfulDispatchStillPersistsAndRefreshesColony() {
        FleetRepository fleets = mock(FleetRepository.class);
        ColonyRepository colonies = mock(ColonyRepository.class);
        FleetSendProcessor processor = new FleetSendProcessor(mock(ConditionChecker.class),
                mock(TargetRepository.class), mock(PlayerRepository.class), fleets,
                colonies, mock(ShipService.class), mock(Core.class));
        Wd wd = mock(Wd.class);
        GIUrl url = mock(GIUrl.class);
        when(wd.url()).thenReturn(url);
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

        try (var navigators = mockStatic(Navigator.class);
             var sleep = mockStatic(SleepUtil.class);
             var readers = mockConstruction(SendFleetGIR.class, (reader, context) -> {
                 when(reader.selectShips(any())).thenReturn(selected);
                 when(reader.parseDurationSeconds()).thenReturn(93_600L);
                 when(reader.parseFleetVisited()).thenReturn(LocalDateTime.now().plusMinutes(1));
                 when(reader.parseFleetBack()).thenReturn(LocalDateTime.now().plusMinutes(2));
                 when(reader.sendFleet(any())).thenReturn(NO_ISSUE);
             })) {
            navigators.when(Navigator::getInstance).thenReturn(navigator);

            assertThat(processor.execute(wd, command)).isEqualTo(NO_ISSUE);
            assertThat(status.getStatus()).isEqualTo(SUCCESS);
            verify(fleets).save(any());
            verify(navigator).add(any(org.enoch.snark.db.entity.FleetEntity.class));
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
            Wd wd = mock(Wd.class);
            GIUrl url = mock(GIUrl.class);
            when(wd.url()).thenReturn(url);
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

            try (var navigators = mockStatic(Navigator.class);
                 var readers = mockConstruction(SendFleetGIR.class, (reader, context) -> {
                     when(reader.selectShips(any())).thenReturn(selected);
                     when(reader.parseDurationSeconds()).thenReturn(10L);
                     when(reader.parseFleetVisited()).thenReturn(LocalDateTime.now().plusMinutes(1));
                     when(reader.parseFleetBack()).thenReturn(LocalDateTime.now().plusMinutes(2));
                     when(reader.sendFleet(any())).thenReturn(rejection);
                 })) {
                navigators.when(Navigator::getInstance).thenReturn(navigator);

                assertThat(processor.execute(wd, command)).isEqualTo(rejection);
                assertThat(status.getStatus()).isEqualTo(FAILED);
                assertThat(status.getIssue()).isEqualTo(rejection);
                verify(fleets, never()).save(any());
                verifyNoInteractions(navigator);
                verify(url, never()).openComponent(any(), any());
            }
        }
    }
}
