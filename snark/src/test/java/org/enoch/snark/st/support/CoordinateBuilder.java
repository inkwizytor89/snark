package org.enoch.snark.st.support;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.instance.model.technology.Building;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.model.to.ShipsMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

public final class CoordinateBuilder {
    private final ColonyRepository repository;
    private final Planet coordinate;
    private final List<Consumer<ColonyEntity>> changes = new ArrayList<>();

    public CoordinateBuilder(String coordinate, ColonyRepository repository) {
        this(Planet.fromUnderscoreString(coordinate), repository);
    }

    public CoordinateBuilder(Planet coordinate, ColonyRepository repository) {
        Objects.requireNonNull(coordinate);
        this.repository = Objects.requireNonNull(repository);
        this.coordinate = new Planet(coordinate.galaxy, coordinate.system, coordinate.position, coordinate.type);
    }

    public CoordinateBuilder ships(String ships) {
        return ships(ShipsMap.parse(Objects.requireNonNull(ships)));
    }

    public CoordinateBuilder ships(ShipsMap ships) {
        Objects.requireNonNull(ships);
        if (ships == ShipsMap.ALL_SHIPS) {
            throw new IllegalArgumentException("All ships is not a concrete fleet");
        }
        ships.forEach((ship, count) -> {
            if (ship == null || count == null || count < 0) {
                throw new IllegalArgumentException("Ship counts must be non-negative and have a ship type");
            }
            changes.add(colony -> colony.put(ship, count));
        });
        return this;
    }

    public CoordinateBuilder resources(String resources) {
        return resources(Resources.parse(Objects.requireNonNull(resources)));
    }

    public CoordinateBuilder resources(Resources resources) {
        Objects.requireNonNull(resources);
        if (resources.metal == null || resources.crystal == null || resources.deuterium == null
                || !Resources.isNormalise(resources)) {
            throw new IllegalArgumentException("Resources must contain non-negative quantities");
        }
        long metal = resources.metal;
        long crystal = resources.crystal;
        long deuterium = resources.deuterium;
        changes.add(colony -> {
            colony.metal = metal;
            colony.crystal = crystal;
            colony.deuterium = deuterium;
        });
        return this;
    }

    public CoordinateBuilder buildings(Map<Building, Long> buildings) {
        Map<Building, Long> levels = Map.copyOf(buildings);
        levels.forEach((building, level) -> {
            if (level < 0) {
                throw new IllegalArgumentException("Building level must be non-negative");
            }
        });
        changes.add(colony -> levels.forEach((building, level) -> {
            switch (building) {
                case moonbase -> colony.moonbase = level;
                case sensorPhalanx -> colony.sensorPhalanx = level;
                case jumpGate -> colony.jumpGate = level;
                default -> colony.put(building, level);
            }
        }));
        return this;
    }

    public CoordinateBuilder configure(Consumer<ColonyEntity> change) {
        changes.add(Objects.requireNonNull(change));
        return this;
    }

    public ColonyEntity build() {
        ColonyEntity colony = new ColonyEntity();
        colony.galaxy = coordinate.galaxy;
        colony.system = coordinate.system;
        colony.position = coordinate.position;
        colony.type = coordinate.type;
        int nextCp = 1;
        while (repository.findByCp(nextCp).isPresent()) {
            nextCp++;
        }
        colony.cp = nextCp;
        changes.forEach(change -> change.accept(colony));
        return repository.saveAndFlush(colony);
    }
}
