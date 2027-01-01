package org.enoch.snark.action.processor;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.enoch.snark.action.command.AnomalyFleetSendCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.common.SleepUtil;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.instance.model.action.condition.AbstractCondition;
import org.enoch.snark.instance.model.action.condition.HasFleetSlotsCondition;
import org.enoch.snark.instance.model.action.condition.HasResourcesCondition;
import org.enoch.snark.instance.model.exception.FleetIsCurrentlyInCombatException;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.uc.ResourceUC;
import org.enoch.snark.instance.service.ConditionChecker;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.ShipService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.enoch.snark.action.command.FollowingAction.DELAY_TO_FLEET_BACK;
import static org.enoch.snark.action.command.FollowingAction.DELAY_TO_FLEET_THERE;
import static org.enoch.snark.action.command.status.ExecutionIssue.*;
import static org.enoch.snark.instance.model.to.ShipsMap.ALL_SHIPS;
import static org.enoch.snark.instance.si.module.consumer.gi.types.Mission.ATTACK;
import static org.enoch.snark.instance.si.module.consumer.gi.types.Mission.SPY;
import static org.enoch.common.type.UrlComponent.FLEETDISPATCH;

/**
 * Validates a fleet dispatch request, converts ship expressions, and persists the outgoing fleet.
 */
@RequiredArgsConstructor
@Component
@Scope("prototype")
public class FleetSendProcessor {

    public static final Long TIME_BUFFER = 3L;

    private final ConditionChecker conditionChecker;
    private final TargetRepository targetRepository;
    private final PlayerRepository playerRepository;
    private final FleetRepository fleetRepository;
    private final ColonyRepository colonyRepository;
    private final ShipService shipService;
    private final Core core;

    public ExecutionIssue execute(GIUrl url, FleetActions gir, SendCommand command) {
        openSendFleetView(url, command);
        if(!isValidated(command)) {
            if (command instanceof AnomalyFleetSendCommand) {
                command.getStatus().setFailed(CONDITION_WONT_FIT);
                return CONDITION_WONT_FIT;
            }
            command.getStatus().setSuccess();
            command.getStatus().setIssue(CONDITION_WONT_FIT);
            return NO_ISSUE;
        }
        ShipsMap shipsMap;
        if(ALL_SHIPS.equals(command.getShipsMap()) && (command.getLeaveShipsMap() == null || command.getLeaveShipsMap().isEmpty())) {
            shipsMap = ALL_SHIPS;
        } else {
            shipsMap = shipService.fromExpressionToValues(command.getShipsMap(), command.createFleetContext());
        }
        if (command instanceof AnomalyFleetSendCommand
                && (shipsMap == null || !command.getShipsMap().entrySet().equals(shipsMap.entrySet()))) {
            return rejectAnomalyShips(command, "Configured anomaly ships are not available");
        }
        ShipsMap takenShipMap = gir.selectShips(shipsMap);
        if (command instanceof AnomalyFleetSendCommand
                && (takenShipMap == null || !shipsMap.entrySet().equals(takenShipMap.entrySet())
                || !gir.hasSelectedShips(shipsMap))) {
            return rejectAnomalyShips(command, "Selected anomaly ships do not match the configured fleet");
        }
        gir.next();
        gir.setSpeed(command.getSpeed());
        gir.fixDoNotWorkingDefaults(command);
        gir.setNewResources(command);

        FleetEntity fleet = new FleetEntity(command);
        fleet.setShips(ALL_SHIPS.equals(takenShipMap) ? command.getSource().getShipsMap() : takenShipMap);

        long durationSeconds = Math.addExact(gir.parseDurationSeconds(), TIME_BUFFER);
        long returnDelaySeconds = Math.multiplyExact(durationSeconds, 2);
        fleet.start = LocalDateTime.now();
        fleet.visited = gir.parseFleetVisited();
        fleet.back = gir.parseFleetBack();

        ExecutionIssue executionIssue = gir.sendFleet(fleet);
        if (!NO_ISSUE.equals(executionIssue)) {
            if (TO_WEAK_PLAYER.equals(executionIssue) && !(command instanceof AnomalyFleetSendCommand)) {
                TargetEntity target = targetRepository.byPlanet(command.getTarget().getPlanet());
                if (target != null) {
                    PlayerEntity player = target.player;
                    player.type = TargetEntity.WEAK;
                    playerRepository.save(player);
                } else {
                    url.openGalaxy(new SystemView(command.getTarget().getPlanet()), null);
                }
            }
            if (CAN_NOT_SENT.equals(executionIssue)) {
                System.err.println("Can not send fleet " + command);
                clearNext(command);
            }
            command.getStatus().setFailed(executionIssue);
            return executionIssue;
        }

        if (command instanceof AnomalyFleetSendCommand) {
            return ACTION_OUTCOME_UNKNOWN;
        }

        fleetRepository.save(fleet);
        Navigator.getInstance().add(fleet);

        if(ATTACK.equals(fleet.mission)) {
            TargetEntity targetEntity = targetRepository.find(fleet.getTarget()).get();
            System.err.println(command.hash()+" "+targetEntity.toPlanet()+" "+ targetEntity.getResources()+"("+targetEntity.getResources().count()+")"+" ss"+ shipsMap +
                    " spied "+timeAgo(targetEntity.lastSpiedOn)+" attacked "+timeAgo(targetEntity.lastAttacked));
        }

        if (SPY.equals(fleet.mission) && fleet.targetPosition!= 16) {
            Optional<TargetEntity> targetEntity = targetRepository.find(fleet.getTarget());
            if (targetEntity.isPresent()) {
                targetEntity.get().lastSpiedOn = fleet.visited;
                targetRepository.save(targetEntity.get());
            }
        }

        if (ATTACK.equals(fleet.mission)) {
            Optional<TargetEntity> targetEntity = targetRepository.find(fleet.getTarget());
            if (targetEntity.isPresent()) {
                targetEntity.get().lastAttacked = fleet.visited;
                targetRepository.save(targetEntity.get());
            }
        }

        updateDelayForAction(command, DELAY_TO_FLEET_THERE, durationSeconds);
        updateDelayForAction(command, DELAY_TO_FLEET_BACK, returnDelaySeconds);
        reloadColony(url, command);

        command.getStatus().setSuccess();
        return NO_ISSUE;
    }

    private ExecutionIssue rejectAnomalyShips(SendCommand command, String reason) {
        command.getStatus().setFailed(CONDITION_WONT_FIT);
        command.getStatus().setReason(reason);
        System.err.println(command.hash() + ": " + reason);
        return CONDITION_WONT_FIT;
    }

    @Transactional
    private void openSendFleetView(GIUrl url, SendCommand command) {
        ColonyEntity colony = url.openSendFleetView(command.getSource(), command.getTarget().getPlanet(), command.getMission());
        colonyRepository.save(colony);
    }

    private boolean isValidated(SendCommand command) {
        List<AbstractCondition> conditions = new ArrayList<>(command.getConditions());
        conditions.add(new HasFleetSlotsCondition(1));
//        conditions.add(new org.enoch.snark.instance.model.action.condition.AreShipsCondition(command.getShipsMap(), command.getLeaveShipsMap(), command.getSource().toPlanet()));
        if(!ResourceUC.isAbstractOrNull(command.getResources())) conditions.add(new HasResourcesCondition(command.getSource().toPlanet(), command.getResources(), command.getLeaveResources()));

        AbstractCondition wontFit = conditionChecker.check(conditions, command);
        if(wontFit != null) {
            String message = command.hash() + "Condition doesn't fit: " + wontFit;
//            throw new RuntimeException(message);
            System.err.println(message);
            return false;
        }
        return true;
    }

    public void clearNext(SendCommand command) {
        command.clearNext();
    }

    private void updateDelayForAction(SendCommand command, String action, Long durationSeconds) {
        if(command.isRequiredAction(action)) {
            command.getFollowingAction().setSecondsToDelay(durationSeconds);
        }
    }

    @Transactional
    private void reloadColony(GIUrl url, SendCommand command) {
        SleepUtil.pause();
        try {
            ColonyEntity colony = url.openComponent(FLEETDISPATCH, command.getSource());
            colonyRepository.save(colony);
        } catch (FleetIsCurrentlyInCombatException e) {
            core.push(new OpenPageCommand(FLEETDISPATCH, command.getSource()));
        }
    }

    public static String timeAgo(LocalDateTime time) {
        if (time == null) {
            return "pierwszy raz";
        }

        Duration duration = Duration.between(time, LocalDateTime.now());
        long totalSeconds = duration.getSeconds();

        long days = totalSeconds / (24 * 3600);
        long hours = (totalSeconds % (24 * 3600)) / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        StringBuilder sb = new StringBuilder();

        if (days > 0) sb.append(days).append(" dni ");
        if (hours > 0) sb.append(hours).append(" godz ");
        if (minutes > 0) sb.append(minutes).append(" min ");
        sb.append(seconds).append(" sek");

        return sb.toString().trim();
    }
}
