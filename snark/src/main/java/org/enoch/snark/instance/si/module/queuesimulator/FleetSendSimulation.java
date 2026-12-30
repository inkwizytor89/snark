package org.enoch.snark.instance.si.module.queuesimulator;

import org.enoch.common.type.Ship;
import org.enoch.snark.action.command.FleetSendCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.service.ShipService;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class FleetSendSimulation {
    public record DispatchResult(Long fleetId, List<String> problems) {}
    private final ColonyRepository colonies;
    private final FleetRepository fleets;
    private final ShipService shipService;

    public FleetSendSimulation(ColonyRepository colonies, FleetRepository fleets, ShipService shipService) {
        this.colonies = colonies;
        this.fleets = fleets;
        this.shipService = shipService;
    }

    @Transactional
    public DispatchResult dispatch(FleetSendCommand command) {
        Long sourceId = Objects.requireNonNull(Objects.requireNonNull(command.getSource(), "source").id, "source id");
        ColonyEntity source = colonies.findById(sourceId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown source colony " + sourceId));
        Objects.requireNonNull(Objects.requireNonNull(command.getTarget(), "target").getPlanet(), "target coordinate");
        Objects.requireNonNull(command.getMission(), "mission");
        ShipsMap ships = resolveShips(command, source);
        Resources resources = resolveResources(command, source);

        for (Map.Entry<Ship, Long> entry : ships.entrySet()) {
            long remaining = Math.subtractExact(source.getBuildingLevel(entry.getKey()), entry.getValue());
            source.put(entry.getKey(), remaining);
        }
        source.metal = adjust(source.metal, -resources.metal, "source metal");
        source.crystal = adjust(source.crystal, -resources.crystal, "source crystal");
        source.deuterium = adjust(source.deuterium, -resources.deuterium, "source deuterium");
        List<String> negative = new ArrayList<>();
        collectNegative(source, negative);
        colonies.save(source);

        FleetEntity fleet = new FleetEntity(command);
        fleet.source = source;
        fleet.setShips(ships);
        fleet.metal = resources.metal;
        fleet.crystal = resources.crystal;
        fleet.deuterium = resources.deuterium;
        fleet.start = LocalDateTime.now();
        fleet.visited = fleet.start;
        fleet = fleets.saveAndFlush(fleet);
        return new DispatchResult(fleet.id, List.copyOf(negative));
    }

    @Transactional
    public List<String> complete(Long fleetId) {
        FleetEntity fleet = fleets.findById(fleetId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown simulated fleet " + fleetId));
        if (fleet.back != null) throw new IllegalStateException("Fleet already completed: " + fleetId);
        ColonyEntity source = colonies.findById(fleet.source.id)
                .orElseThrow(() -> new IllegalStateException("Missing source colony for fleet " + fleetId));
        ColonyEntity destination = null;
        if (fleet.mission == Mission.TRANSPORT || fleet.mission == Mission.STATIONED) {
            Planet target = fleet.getTarget();
            destination = colonies.findAll().stream()
                    .filter(colony -> colony.toPlanet().equals(target))
                    .findFirst().orElse(null);
            if (destination != null && destination.id.equals(source.id)) destination = source;
            if (destination != null) {
                destination.metal = adjust(destination.metal, fleet.metal, "destination metal");
                destination.crystal = adjust(destination.crystal, fleet.crystal, "destination crystal");
                destination.deuterium = adjust(destination.deuterium, fleet.deuterium, "destination deuterium");
                if (fleet.mission == Mission.STATIONED) addShips(destination, fleet.getShips());
                colonies.save(destination);
            }
        }
        if (fleet.mission.isComingBack()) {
            addShips(source, fleet.getShips());
            if (fleet.mission != Mission.TRANSPORT) {
                source.metal = adjust(source.metal, fleet.metal, "source metal");
                source.crystal = adjust(source.crystal, fleet.crystal, "source crystal");
                source.deuterium = adjust(source.deuterium, fleet.deuterium, "source deuterium");
            }
            colonies.save(source);
        }
        List<String> negative = new ArrayList<>();
        collectNegative(source, negative);
        if (destination != null && destination != source) collectNegative(destination, negative);
        fleet.back = LocalDateTime.now();
        fleets.save(fleet);
        return List.copyOf(negative);
    }

    private void addShips(ColonyEntity colony, ShipsMap ships) {
        ships.forEach((ship, count) -> colony.put(ship, Math.addExact(colony.getBuildingLevel(ship), count)));
    }

    private void collectNegative(ColonyEntity colony, List<String> negative) {
        for (Ship ship : Ship.values()) {
            long count = colony.getBuildingLevel(ship);
            if (count < 0) negative.add(colony.toPlanet() + " " + ship + ": " + count);
        }
        if (colony.metal != null && colony.metal < 0) negative.add(colony.toPlanet() + " metal: " + colony.metal);
        if (colony.crystal != null && colony.crystal < 0) negative.add(colony.toPlanet() + " crystal: " + colony.crystal);
        if (colony.deuterium != null && colony.deuterium < 0) negative.add(colony.toPlanet() + " deuterium: " + colony.deuterium);
    }

    private Long adjust(Long balance, long change, String name) {
        if (balance == null) {
            if (change == 0) return null;
            throw new IllegalStateException("Unknown " + name + " balance");
        }
        return Math.addExact(balance, change);
    }

    private ShipsMap resolveShips(FleetSendCommand command, ColonyEntity source) {
        ShipsMap requested = Objects.requireNonNull(command.getShipsMap(), "ships");
        ShipsMap leave = command.getLeaveShipsMap();
        ShipsMap result = new ShipsMap();
        if (requested == ShipsMap.ALL_SHIPS) {
            source.getShipsMap().forEach((ship, count) -> {
                long keep = leave == null ? 0 : leave == ShipsMap.ALL_SHIPS ? count : leave.getOrDefault(ship, 0L);
                if (keep < 0) throw new IllegalArgumentException("Invalid ship leave count for " + ship);
                result.put(ship, Math.max(0, count - keep));
            });
        } else {
            requested.forEach((ship, amount) -> {
                Objects.requireNonNull(ship, "ship");
                Objects.requireNonNull(amount, "ship count");
                if (ship == Ship.solarSatellite) {
                    throw new IllegalArgumentException("Solar satellites cannot be sent in a fleet");
                }
                long count;
                if (amount.equals(ShipsMap.TRANSPORT_COUNT)) {
                    count = shipService.calculateShipCountForTransport(ship, source.getResources());
                } else if (amount.equals(ShipsMap.ATTACK_COUNT)) {
                    var target = Objects.requireNonNull(command.getTarget().planetData(), "target data");
                    count = Math.multiplyExact(shipService.calculateShipCountForTransport(ship, target.getResources()), 76) / 100;
                } else if (amount < 0) {
                    throw new IllegalArgumentException("Invalid ship count for " + ship + ": " + amount);
                } else {
                    count = amount;
                }
                result.put(ship, count);
            });
        }
        return result;
    }

    private Resources resolveResources(FleetSendCommand command, ColonyEntity source) {
        Resources requested = command.getResources();
        if (requested == null || requested == Resources.nothing) return new Resources(0, 0, 0);
        if (requested == Resources.everything) {
            Resources leave = command.getLeaveResources();
            if (leave == null) leave = Resources.nothing;
            validateResources(leave);
            return new Resources(Math.max(0, Math.subtractExact(known(source.metal, "source metal"), leave.metal)),
                    Math.max(0, Math.subtractExact(known(source.crystal, "source crystal"), leave.crystal)),
                    Math.max(0, Math.subtractExact(known(source.deuterium, "source deuterium"), leave.deuterium)));
        }
        validateResources(requested);
        return new Resources(requested.metal, requested.crystal, requested.deuterium);
    }

    private void validateResources(Resources resources) {
        if (resources.metal == null || resources.crystal == null || resources.deuterium == null
                || resources.metal < 0 || resources.crystal < 0 || resources.deuterium < 0) {
            throw new IllegalArgumentException("Resources must contain non-negative quantities");
        }
    }

    private long known(Long balance, String name) {
        if (balance == null) throw new IllegalStateException("Unknown " + name + " balance");
        return balance;
    }
}
