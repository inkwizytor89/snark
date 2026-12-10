package org.enoch.snark.instance.si.module.expedition;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.PlanetData;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.service.CoordinateExpressionService;
import org.enoch.snark.instance.si.module.AbstractThread;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static org.enoch.common.type.Ship.*;
import static org.enoch.snark.instance.model.to.ShipsMap.NO_SHIPS;

/**
 * See {@code doc/domain/thread/expedition.md} for the thread's behavior and configuration.
 */
@Slf4j
@RequiredArgsConstructor
public class ExpeditionThread extends AbstractThread {

    public static final String threadType = ExpeditionDefinition.THREAD_TYPE;
    public static final ShipsMap DEFAULT_SHIPS = ShipsMap.parse(ExpeditionDefinition.DEFAULT_SHIPS_VALUE);
    public static final String SYSTEM_SHIFT = ExpeditionDefinition.SYSTEM_SHIFT;

    private final FleetRepository fleetRepository;
    private final ConfigRepository configRepository;
    private ExpeditionDefinition config;

    @Override
    protected void onStart() {
        super.onStart();
        config = new ExpeditionDefinition();
        config.update(configRepository.findByThread_Module_NameAndThread_Name(
                threadEntity.module.name, "main"));
        config.update(threadEntity.configs);
    }

    @Override
    protected void onStep() {
        if (noFreeSlotsForExpedition()) return;
        else pause.update("1S");
        if (container.anyNotProcessed()) return;

        ColonyEntity bestColony;
        String sourceExpression = config.getSource();
        if (sourceExpression == null || sourceExpression.isBlank()) {
            sourceExpression = CoordinateExpressionService.ALL;
        }
        List<ColonyEntity> source = expressionService.evaluateCoordinates(sourceExpression)
                .stream().map(PlanetData::getColony).collect(Collectors.toList());
        ShipsMap requiredShipMap = config.getShips();
        if (enoughShipsForAllRequiredExpeditions(source, requiredShipMap)) {
            List<ColonyEntity> possibleColonies = canSendExpeditons(source, requiredShipMap);
            bestColony = findBest(possibleColonies);
        } else {
            List<ColonyEntity> possibleColonies = possibleColonies(source);
            bestColony = specifyBestColony(possibleColonies);
            requiredShipMap = specifyShips(bestColony, possibleColonies);
            if(NO_SHIPS.equals(requiredShipMap)) {
                throw new RuntimeException("Can not specify any expedition from "+source);
            }
        }
        refreshSingleListCommand(createFleetSendCommand(bestColony, requiredShipMap));
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        return config.threadConfiguration(threadEntity.name, threadEntity.module.name);
    }

    private ShipsMap specifyShips(ColonyEntity colony, List<ColonyEntity> colonies) {
        int expeditionFreeSlots = Navigator.getExpeditionFreeSlots();

        double sum = colonies.stream()
                .mapToLong(colonyEntity -> colonyEntity.getShipsMap().getTransportUnitCount())
                .sum();
        long avgExpeditionTransportUnit = Math.round(sum / expeditionFreeSlots);

        Long colonyTransportUnitCount = colony.getShipsMap().getTransportUnitCount();
        long expeditionCount = Math.round((double) colonyTransportUnitCount / avgExpeditionTransportUnit);

        ShipsMap shipsMap = new ShipsMap();
        if (colony.explorer > 0) shipsMap.put(explorer, 1L);
        if(expeditionCount <= 1) {
            shipsMap.put(transporterSmall, colony.transporterSmall);
            shipsMap.put(transporterLarge, colony.transporterLarge);
        } else {
            long singleExpeditionTransportUnit = colonyTransportUnitCount / expeditionCount;
            long neededLargeTransporter = (long) Math.ceil((double) singleExpeditionTransportUnit / 5);
            if(colony.transporterLarge >= neededLargeTransporter) {
                shipsMap.put(transporterLarge, neededLargeTransporter);
            } else {
                shipsMap.put(transporterLarge, colony.transporterLarge);
                singleExpeditionTransportUnit -= 5 * colony.transporterLarge;
                shipsMap.put(transporterSmall, singleExpeditionTransportUnit);
            }
        }
        return shipsMap;
    }

    private FleetSendCommand createFleetSendCommand(ColonyEntity bestColony, ShipsMap ships) {
        FleetSendCommand command = new FleetSendCommand();
        command.setSource(bestColony);
        TargetEntity space = new TargetEntity(bestColony.toPlanet().toSpace());
        Integer systemShift = Objects.requireNonNullElse(config.getSystemShift(), 0);
        space.system += systemShift;
        command.setTarget(new PlanetData(space));
        command.setMission(Mission.EXPEDITION);
        command.setShipsMap(ships);
        command.generateHash(threadType, null);
//        command.addConditions(singletonList(new AreShipsCondition(ships, null, command.getSource().toPlanet())));
        return command;
    }

    private ColonyEntity findBest(List<ColonyEntity> colonies) {
        List<FleetEntity> historicExpedition = fleetRepository.findAll().stream()
                .filter(fleet -> Mission.EXPEDITION.equals(fleet.mission))
                .filter(fleet -> fleet.visited.getDayOfYear() == LocalDateTime.now().getDayOfYear())
                .filter(fleet -> colonies.stream().map(colony -> new Planet(colony.galaxy, colony.system, 16, ColonyType.PLANET)).toList()
                        .contains(fleet.getTarget()))
                .toList();

        Map<ColonyEntity, Long> countMap = new HashMap<>();
        for (ColonyEntity colony : colonies) {
            long count = historicExpedition.stream()
                    .filter(fleetEntity -> fleetEntity.targetGalaxy.equals(colony.galaxy))
                    .filter(fleetEntity -> fleetEntity.targetSystem.equals(colony.system))
                    .count();
            countMap.put(colony, count);
        }

        long min = countMap.values().stream()
                .mapToLong(Long::longValue)
                .min()
                .orElseThrow();
        List<ColonyEntity> minColonies = countMap.entrySet().stream()
                .filter(e -> e.getValue().equals(min))
                .map(Map.Entry::getKey)
                .toList();
        List<ColonyEntity> moons = minColonies.stream()
                .filter(colonyEntity -> ColonyType.MOON.equals(colonyEntity.type)).toList();

        if(!moons.isEmpty()) return moons.getFirst();
        return minColonies.getFirst();
    }

    private List<ColonyEntity> canSendExpeditons(List<ColonyEntity> source, ShipsMap ships) {
        // todo hasEnoughShips
        // todo hasEnoughtDeuter
        // todo without expedition if can excape from attack
        ShipsMap requiredShips = new ShipsMap();
        if(ships.containsKey(explorer)) requiredShips.put(explorer, ships.shipCount(explorer));
        if(ships.containsKey(transporterLarge))  requiredShips.put(transporterLarge, ships.shipCount(transporterLarge));
        if(ships.containsKey(transporterSmall))  requiredShips.put(transporterSmall, ships.shipCount(transporterSmall));

        return source.stream().filter(colony -> colony.hasEnoughShips(requiredShips)).collect(Collectors.toList());
    }

    private List<ColonyEntity> possibleColonies(List<ColonyEntity> source) {
        List<ColonyEntity> withExplorer = source.stream().filter(colony -> colony.explorer > 0).collect(Collectors.toList());
        List<ColonyEntity> goodColonies = withExplorer.isEmpty() ? source : withExplorer;
        double sum = source.stream()
                .mapToLong(colonyEntity -> colonyEntity.getShipsMap().getTransportUnitCount())
                .sum();
        double limit = sum * 30 / 100 / source.size();
        List<ColonyEntity> possibleColonies = goodColonies.stream().filter(colony -> colony.getShipsMap().getTransportUnitCount() > limit).toList();
        if(possibleColonies.isEmpty()) {
            throw new IllegalStateException("No colonies with required transport limit "+limit+" "+ transporterSmall.name());
        }
        return possibleColonies;
    }

    private ColonyEntity specifyBestColony(List<ColonyEntity> source) {
        ColonyEntity best = source.getFirst();
        Long maxTransportUnitCount = best.getShipsMap().getTransportUnitCount();
        for(ColonyEntity colony : source) {
            Long transportUnitCount = colony.getShipsMap().getTransportUnitCount();
            if(maxTransportUnitCount < transportUnitCount) {
                maxTransportUnitCount = transportUnitCount;
                best = colony;
            }
        }
        return best;
    }

    private boolean enoughShipsForAllRequiredExpeditions(List<ColonyEntity> source, ShipsMap requiredShipMap) {
        int expeditionFreeSlots = Navigator.getExpeditionFreeSlots();
        long potentialExpedition = 0;

        Long requiredTransportUnitCount = requiredShipMap.getTransportUnitCount();

        for(ColonyEntity colony : source) {
            ShipsMap colonyShipsMap = colony.getShipsMap();
            Long colonyTransportUnitCount = colonyShipsMap.getTransportUnitCount();

            long count = colonyTransportUnitCount / requiredTransportUnitCount;
            Long explorerCount = colonyShipsMap.shipCount(explorer);

            if(explorerCount >= count) potentialExpedition += count;
            else potentialExpedition += explorerCount;

            if (potentialExpedition >= expeditionFreeSlots) return true;
        }
        return false;
    }

    private boolean noFreeSlotsForExpedition() {
        return Navigator.getExpeditionFreeSlots() <= 0;
    }
}
