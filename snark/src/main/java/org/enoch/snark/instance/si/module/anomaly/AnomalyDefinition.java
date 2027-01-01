package org.enoch.snark.instance.si.module.anomaly;

import lombok.Getter;
import org.enoch.common.config.ConfigDefinition;
import org.enoch.common.config.ThreadDefinition;
import org.enoch.common.type.Coordinate;
import org.enoch.common.type.Ship;
import org.enoch.common.type.ShipMap;
import org.enoch.snark.config.ThreadConfig;
import org.enoch.snark.db.entity.ConfigEntity;
import org.enoch.snark.instance.model.to.ShipsMap;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@Getter
public class AnomalyDefinition implements ThreadConfig {

    public static final String THREAD_TYPE = "anomaly";
    public static final String SOURCE = "source";
    public static final String SHIPS = "ships";
    private static final String DESCRIPTION = "Discovers an anomaly and dispatches a fleet, with manual outcome reconciliation.";

    private String source = "";
    private String ships = "";

    public void update(List<ConfigEntity> configs) {
        for (ConfigEntity config : configs) {
            switch (config.key) {
                case SOURCE -> source = config.value;
                case SHIPS -> ships = config.value;
                default -> { }
            }
        }
    }

    public void validate() {
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("Anomaly source is required");
        }
        parseShips();
    }

    public ShipsMap parseShips() {
        return parseShips(ships);
    }

    public static ShipsMap parseShips(String ships) {
        if (ships == null || ships.isBlank()) {
            throw new IllegalArgumentException("Anomaly ships are required");
        }
        Set<Ship> seen = EnumSet.noneOf(Ship.class);
        for (String entry : ships.split(",", -1)) {
            String[] parts = entry.split(":", -1);
            if (parts.length != 2 || !parts[1].matches("\\d+(?:\\.\\d+)*(?:kk|k|m)?")) {
                throw new IllegalArgumentException("Invalid anomaly ships: " + ships);
            }
            final Ship ship;
            try {
                ship = Ship.valueOf(parts[0]);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Invalid anomaly ships: " + ships, exception);
            }
            if (ship == Ship.solarSatellite || !seen.add(ship)) {
                throw new IllegalArgumentException("Invalid or duplicate anomaly ship: " + ship);
            }
        }
        final ShipsMap parsed;
        try {
            parsed = ShipsMap.parse(ships);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid anomaly ships: " + ships, exception);
        }
        if (parsed.isEmpty() || parsed.entrySet().stream()
                .anyMatch(entry -> entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0)) {
            throw new IllegalArgumentException("Anomaly ships must contain positive ship counts");
        }
        return parsed;
    }

    public static ThreadDefinition threadDefinition() {
        return new ThreadDefinition(THREAD_TYPE, THREAD_TYPE, DESCRIPTION, List.of(
                new ConfigDefinition(SOURCE, "", Coordinate.class, false, "Source colony for anomaly missions."),
                new ConfigDefinition(SHIPS, "", ShipMap.class, false, "Ships sent to each anomaly.")));
    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        ThreadDefinition definition = threadDefinition();
        List<ConfigDefinition> configs = new ArrayList<>();
        for (ConfigDefinition config : definition.getConfigs()) {
            String value = switch (config.getKey()) {
                case SOURCE -> source;
                case SHIPS -> ships;
                default -> config.getValue();
            };
            configs.add(new ConfigDefinition(config.getKey(), value, config.getType(),
                    config.isTemporary(), config.getDescription()));
        }
        ThreadDefinition configured = new ThreadDefinition(
                thread, definition.getType(), definition.getDescription(), configs);
        configured.setModule(module);
        return configured;
    }
}
