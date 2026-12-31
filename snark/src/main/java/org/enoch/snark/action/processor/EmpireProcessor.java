package org.enoch.snark.action.processor;

import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;
import org.enoch.snark.action.command.EmpireLoadCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader.EmpireSnapshot;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Field;
import java.util.*;

@Slf4j
@Component
@Scope("prototype")
public class EmpireProcessor {
    private static final Set<String> EMPIRE_FIELDS = Set.of(
            "metal", "crystal", "deuterium", "energy",
            "metalMine", "crystalMine", "deuteriumSynthesizer", "solarPlant", "fusionPlant",
            "solarSatellite", "metalStorage", "crystalStorage", "deuteriumStorage",
            "roboticsFactory", "shipyard", "researchLaboratory", "allianceDepot", "missileSilo",
            "naniteFactory", "terraformer", "repairDock", "moonbase", "sensorPhalanx", "jumpGate",
            "rocketLauncher", "laserCannonLight", "laserCannonHeavy", "gaussCannon", "ionCannon",
            "plasmaCannon", "shieldDomeSmall", "shieldDomeLarge", "missileInterceptor",
            "missileInterplanetary", "fighterLight", "fighterHeavy", "cruiser", "battleship",
            "interceptor", "bomber", "destroyer", "deathstar", "transporterSmall", "transporterLarge",
            "colonyShip", "recycler", "espionageProbe", "reaper", "explorer");
    private static final List<String> LIFEFORM_FIELDS = List.of(
            "lifeformTech11101", "lifeformTech11102", "lifeformTech11103", "lifeformTech11104",
            "lifeformTech11105", "lifeformTech11106", "lifeformTech11107", "lifeformTech11108",
            "lifeformTech11109", "lifeformTech11110", "lifeformTech11111", "lifeformTech11112",
            "lifeformTech12101", "lifeformTech12102", "lifeformTech12103", "lifeformTech12104",
            "lifeformTech12105", "lifeformTech12106", "lifeformTech12107", "lifeformTech12108",
            "lifeformTech12109", "lifeformTech12110", "lifeformTech12111", "lifeformTech12112",
            "lifeformTech13101", "lifeformTech13102", "lifeformTech13103", "lifeformTech13104",
            "lifeformTech13105", "lifeformTech13106", "lifeformTech13107", "lifeformTech13108",
            "lifeformTech13109", "lifeformTech13110", "lifeformTech13111", "lifeformTech13112",
            "lifeformTech14101", "lifeformTech14102", "lifeformTech14103", "lifeformTech14104",
            "lifeformTech14105", "lifeformTech14106", "lifeformTech14107", "lifeformTech14108",
            "lifeformTech14109", "lifeformTech14110", "lifeformTech14111", "lifeformTech14112");
    private static final List<String> RESEARCH_FIELDS = List.of(
            "energyTechnology", "laserTechnology", "ionTechnology", "hyperspaceTechnology",
            "plasmaTechnology", "combustionDriveTechnology", "impulseDriveTechnology",
            "hyperspaceDriveTechnology", "espionageTechnology", "computerTechnology",
            "astrophysicsTechnology", "researchNetworkTechnology", "gravitonTechnology",
            "weaponsTechnology", "shieldingTechnology", "armorTechnology");

    private final ColonyRepository colonyRepository;
    private final FleetRepository fleetRepository;
    private final PlayerRepository playerRepository;
    private final ExpressionService expressionService;
    private final TransactionTemplate transaction;

    public EmpireProcessor(ColonyRepository colonyRepository, FleetRepository fleetRepository,
                           PlayerRepository playerRepository, ExpressionService expressionService,
                           PlatformTransactionManager transactionManager) {
        this.colonyRepository = colonyRepository;
        this.fleetRepository = fleetRepository;
        this.playerRepository = playerRepository;
        this.expressionService = expressionService;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(Transactional.TxType.NOT_SUPPORTED)
    public ExecutionIssue execute(EmpireReader reader, EmpireLoadCommand command) {
        EmpireSnapshot snapshot;
        try {
            snapshot = reader.loadEmpire();
            validate(snapshot);
        } catch (RuntimeException exception) {
            log.error("Failed to load empire data", exception);
            return ExecutionIssue.OTHER;
        }

        List<ColonyEntity> existing = colonyRepository.findAll();
        Map<Integer, ColonyEntity> existingByCp = new HashMap<>();
        existing.forEach(colony -> existingByCp.put(colony.cp, colony));
        List<ColonyEntity> loaded = connectColonyPairs(snapshot.colonies());
        Set<Integer> successfullySaved = new HashSet<>();
        boolean failed = false;
        for (ColonyEntity incoming : loaded) {
            ColonyEntity stored = existingByCp.get(incoming.cp);
            boolean isNew = stored == null;
            if (isNew) {
                stored = incoming;
                stored.level = 1L;
                stored.formsLevel = 1L;
                stored.tags = stored.toString();
            } else {
                copyEmpireData(incoming, stored);
                stored.galaxy = incoming.galaxy;
                stored.system = incoming.system;
                stored.position = incoming.position;
                stored.type = incoming.type;
                stored.cpm = incoming.cpm;
            }
            ColonyEntity colonyToSave = stored;
            try {
                transaction.executeWithoutResult(status -> colonyRepository.saveAndFlush(colonyToSave));
                successfullySaved.add(incoming.cp);
            } catch (RuntimeException exception) {
                failed = true;
                log.error("Failed saving empire colony cp={} coordinates={}", incoming.cp,
                        incoming.getCordinate(), exception);
            }
        }

        boolean allSaved = successfullySaved.size() == loaded.size();
        if (allSaved) {
            for (ColonyEntity colony : existing) {
                if (loaded.stream().noneMatch(incoming -> Objects.equals(incoming.cp, colony.cp))) {
                    try {
                        ColonyEntity removed = colony;
                        transaction.executeWithoutResult(status -> {
                            fleetRepository.deleteBySource(removed);
                            colonyRepository.delete(removed);
                            colonyRepository.flush();
                        });
                    } catch (RuntimeException exception) {
                        failed = true;
                        log.error("Failed removing colony no longer present in empire cp={} coordinates={}",
                                colony.cp, colony.getCordinate(), exception);
                    }
                }
            }
        }

        try {
            transaction.executeWithoutResult(status -> saveResearch(snapshot.research()));
        } catch (RuntimeException exception) {
            failed = true;
            log.error("Failed saving main player research from empire page", exception);
        }

        if (!successfullySaved.isEmpty()) {
            expressionService.invalidateAll();
        }
        ColonyEntity lastVisited = Core.getLastVisited();
        ColonyEntity refreshedLastVisited = lastVisited == null
                ? null
                : colonyRepository.findByCp(lastVisited.cp).orElse(null);
        if (refreshedLastVisited == null && !successfullySaved.isEmpty()) {
            refreshedLastVisited = loaded.stream()
                    .map(colony -> colony.cp)
                    .filter(successfullySaved::contains)
                    .map(cp -> colonyRepository.findByCp(cp).orElse(null))
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        }
        Core.setLastVisited(refreshedLastVisited);
        return failed ? ExecutionIssue.OTHER : ExecutionIssue.NO_ISSUE;
    }

    private static void validate(EmpireSnapshot snapshot) {
        if (snapshot == null || snapshot.colonies() == null || snapshot.colonies().isEmpty()) {
            throw new IllegalStateException("Empire snapshot contains no colonies");
        }
        Set<Integer> ids = new HashSet<>();
        for (ColonyEntity colony : snapshot.colonies()) {
            if (colony.cp == null || !ids.add(colony.cp)) {
                throw new IllegalStateException("Empire snapshot has a missing or duplicate colony identifier");
            }
        }
    }

    private static List<ColonyEntity> connectColonyPairs(List<ColonyEntity> colonies) {
        Map<String, ColonyEntity> byCoordinateAndType = new HashMap<>();
        for (ColonyEntity colony : colonies) {
            byCoordinateAndType.put(coordinateKey(colony), colony);
        }
        for (ColonyEntity colony : colonies) {
            ColonyEntity other = byCoordinateAndType.get(coordinateKey(colony,
                    colony.is(ColonyType.PLANET) ? ColonyType.MOON : ColonyType.PLANET));
            colony.cpm = other == null ? null : other.cp;
        }
        return colonies;
    }

    private static String coordinateKey(ColonyEntity colony) {
        return coordinateKey(colony, colony.type);
    }

    private static String coordinateKey(ColonyEntity colony,
                                        ColonyType type) {
        return colony.galaxy + ":" + colony.system + ":" + colony.position + ":" + type;
    }

    private static void copyEmpireData(ColonyEntity source, ColonyEntity target) {
        for (String name : EMPIRE_FIELDS) {
            copyField(source, target, name);
        }
        for (String name : LIFEFORM_FIELDS) {
            copyField(source, target, name);
        }
    }

    private static void copyField(ColonyEntity source, ColonyEntity target, String name) {
        try {
            Field field = source.getClass().getSuperclass().getField(name);
            Object value = field.get(source);
            if (value != null) {
                field.set(target, value);
            }
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Missing colony field for empire value: " + name, exception);
        }
    }

    private void saveResearch(Map<String, Long> research) {
        if (research == null || research.isEmpty()) {
            throw new IllegalStateException("Empire snapshot contains no research values");
        }
        PlayerEntity player = playerRepository.mainPlayer();
        for (String name : RESEARCH_FIELDS) {
            Long value = research.get(name);
            if (value == null) {
                throw new IllegalStateException("Empire snapshot is missing research value: " + name);
            }
            try {
                PlayerEntity.class.getField(name).set(player, value);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Missing player research field: " + name, exception);
            }
        }
        playerRepository.saveAndFlush(player);
    }
}
