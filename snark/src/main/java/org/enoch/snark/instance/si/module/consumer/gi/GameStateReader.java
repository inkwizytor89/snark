package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.instance.model.exception.FleetIsCurrentlyInCombatException;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.model.uc.TechnologyUC;
import org.enoch.snark.instance.service.TechnologyService;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

public final class GameStateReader {
    private static final String TECHNOLOGIES = "technologies";
    private final BrowserNode root;

    public GameStateReader(BrowserNode root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    public Long updateQueue(ColonyEntity colony, String queueType) {
        List<BrowserNode> elements = root.findAllId(queueType);
        if (elements.isEmpty()) {
            return null;
        }
        BrowserNode queue = elements.getFirst();
        List<BrowserNode> data = queue.findAllClass("data");
        if (data.isEmpty()) {
            TechnologyService.getInstance().clean(colony, queueType);
            return null;
        }
        long seconds = Duration.parse(queue.findTag("time").attribute("datetime")).getSeconds();
        String onclick = data.getFirst().findTag("a").attribute("onclick");
        Matcher matcher = Pattern.compile("\\D+(\\d+).+").matcher(onclick);
        Long technologyId = matcher.find() ? Long.parseLong(matcher.group(1)) : null;
        TechnologyService.getInstance().update(colony, queueType, LocalDateTime.now().plusSeconds(seconds),
                TechnologyUC.parse(technologyId));
        return seconds;
    }

    private Long getRawValue(BrowserNode root, String id) {
        return Long.parseLong(root.findId(id).attribute("data-raw"));
    }

    public void updateResources(ColonyEntity colony) {
        BrowserNode resources = root.findId("resources");
        long metal = getRawValue(resources, "resources_metal");
        long crystal = getRawValue(resources, "resources_crystal");
        long deuterium = getRawValue(resources, "resources_deuterium");
        long energy = getRawValue(resources, "resources_energy");
        colony.metal = metal;
        colony.crystal = crystal;
        colony.deuterium = deuterium;
        colony.energy = energy;
        colony.save();
    }

    public void updateDefence(ColonyEntity colony) {
        BrowserNode technologies = root.findId(TECHNOLOGIES);
        Map<String, Long> amounts = readAmounts(technologies, List.of("rocketLauncher", "laserCannonLight", "laserCannonHeavy", "gaussCannon",
                "ionCannon", "plasmaCannon", "shieldDomeSmall", "shieldDomeLarge"));
        colony.rocketLauncher = amounts.get("rocketLauncher");
        colony.laserCannonLight = amounts.get("laserCannonLight");
        colony.laserCannonHeavy = amounts.get("laserCannonHeavy");
        colony.gaussCannon = amounts.get("gaussCannon");
        colony.ionCannon = amounts.get("ionCannon");
        colony.plasmaCannon = amounts.get("plasmaCannon");
        colony.shieldDomeSmall = amounts.get("shieldDomeSmall");
        colony.shieldDomeLarge = amounts.get("shieldDomeLarge");
//        colony.missileInterceptor = getAmount(technologies,"missileInterceptor");
//        colony.missileInterplanetary = getAmount(technologies,"missileInterplanetary");
        colony.save();
    }

    public void updateFleet(ColonyEntity colony) {
        List<BrowserNode> warnings = root.findAllId("warning");
        if (warnings.size() == 0) {
            BrowserNode technologies = root.findId(TECHNOLOGIES);
            Map<String, Long> amounts = readAmounts(technologies, List.of("fighterLight", "fighterHeavy", "cruiser", "battleship",
                    "interceptor", "bomber", "destroyer", "deathstar",
                    "reaper", "explorer", "transporterSmall", "transporterLarge",
                    "colonyShip", "recycler", "espionageProbe"));
            colony.fighterLight = amounts.get("fighterLight");
            colony.fighterHeavy = amounts.get("fighterHeavy");
            colony.cruiser = amounts.get("cruiser");
            colony.battleship = amounts.get("battleship");
            colony.interceptor = amounts.get("interceptor");
            colony.bomber = amounts.get("bomber");
            colony.destroyer = amounts.get("destroyer");
            colony.deathstar = amounts.get("deathstar");
            colony.reaper = amounts.get("reaper");
            colony.explorer = amounts.get("explorer");
            colony.transporterSmall = amounts.get("transporterSmall");
            colony.transporterLarge = amounts.get("transporterLarge");
            colony.colonyShip = amounts.get("colonyShip");
            colony.recycler = amounts.get("recycler");
            colony.espionageProbe = amounts.get("espionageProbe");
        } else {
            String warningInfo = warnings.get(0).findTag("p").text();
            if(warningInfo.contains("."))
                throw new FleetIsCurrentlyInCombatException(colony);
            colony.fighterLight = 0L;
            colony.fighterHeavy = 0L;
            colony.cruiser = 0L;
            colony.battleship = 0L;
            colony.interceptor = 0L;
            colony.bomber = 0L;
            colony.destroyer = 0L;
            colony.deathstar = 0L;
            colony.reaper = 0L;
            colony.explorer = 0L;
            colony.transporterSmall = 0L;
            colony.transporterLarge = 0L;
            colony.colonyShip = 0L;
            colony.recycler = 0L;
            colony.espionageProbe = 0L;
        }
        colony.save();

    }

    public void updateLifeform(ColonyEntity colony) {
        List<BrowserNode> raceToChoose = root.findAllClass("lfsettingsContent");
        if(!raceToChoose.isEmpty()) {
            return;
        }
        BrowserNode technologies = root.findId(TECHNOLOGIES);
        if(!root.findAllClass("lifeformTech14101").isEmpty()) {
            Map<String, Long> levels = readLifeformLevels(technologies, 14100);
            colony.lifeformTech14101 = levels.get("lifeformTech14101");
            colony.lifeformTech14102 = levels.get("lifeformTech14102");
            colony.lifeformTech14103 = levels.get("lifeformTech14103");
            colony.lifeformTech14104 = levels.get("lifeformTech14104");
            colony.lifeformTech14105 = levels.get("lifeformTech14105");
            colony.lifeformTech14106 = levels.get("lifeformTech14106");
            colony.lifeformTech14107 = levels.get("lifeformTech14107");
            colony.lifeformTech14108 = levels.get("lifeformTech14108");
            colony.lifeformTech14109 = levels.get("lifeformTech14109");
            colony.lifeformTech14110 = levels.get("lifeformTech14110");
            colony.lifeformTech14111 = levels.get("lifeformTech14111");
            colony.lifeformTech14112 = levels.get("lifeformTech14112");
            colony.save();
        } else if(!root.findAllClass("lifeformTech13101").isEmpty()) {
            Map<String, Long> levels = readLifeformLevels(technologies, 13100);
            colony.lifeformTech13101 = levels.get("lifeformTech13101");
            colony.lifeformTech13102 = levels.get("lifeformTech13102");
            colony.lifeformTech13103 = levels.get("lifeformTech13103");
            colony.lifeformTech13104 = levels.get("lifeformTech13104");
            colony.lifeformTech13105 = levels.get("lifeformTech13105");
            colony.lifeformTech13106 = levels.get("lifeformTech13106");
            colony.lifeformTech13107 = levels.get("lifeformTech13107");
            colony.lifeformTech13108 = levels.get("lifeformTech13108");
            colony.lifeformTech13109 = levels.get("lifeformTech13109");
            colony.lifeformTech13110 = levels.get("lifeformTech13110");
            colony.lifeformTech13111 = levels.get("lifeformTech13111");
            colony.lifeformTech13112 = levels.get("lifeformTech13112");
            colony.save();
        } else if(!root.findAllClass("lifeformTech12101").isEmpty()) {
            Map<String, Long> levels = readLifeformLevels(technologies, 12100);
            colony.lifeformTech12101 = levels.get("lifeformTech12101");
            colony.lifeformTech12102 = levels.get("lifeformTech12102");
            colony.lifeformTech12103 = levels.get("lifeformTech12103");
            colony.lifeformTech12104 = levels.get("lifeformTech12104");
            colony.lifeformTech12105 = levels.get("lifeformTech12105");
            colony.lifeformTech12106 = levels.get("lifeformTech12106");
            colony.lifeformTech12107 = levels.get("lifeformTech12107");
            colony.lifeformTech12108 = levels.get("lifeformTech12108");
            colony.lifeformTech12109 = levels.get("lifeformTech12109");
            colony.lifeformTech12110 = levels.get("lifeformTech12110");
            colony.lifeformTech12111 = levels.get("lifeformTech12111");
            colony.lifeformTech12112 = levels.get("lifeformTech12112");
            colony.save();
        } else if(!root.findAllClass("lifeformTech11101").isEmpty()) {
            Map<String, Long> levels = readLifeformLevels(technologies, 11100);
            colony.lifeformTech11101 = levels.get("lifeformTech11101");
            colony.lifeformTech11102 = levels.get("lifeformTech11102");
            colony.lifeformTech11103 = levels.get("lifeformTech11103");
            colony.lifeformTech11104 = levels.get("lifeformTech11104");
            colony.lifeformTech11105 = levels.get("lifeformTech11105");
            colony.lifeformTech11106 = levels.get("lifeformTech11106");
            colony.lifeformTech11107 = levels.get("lifeformTech11107");
            colony.lifeformTech11108 = levels.get("lifeformTech11108");
            colony.lifeformTech11109 = levels.get("lifeformTech11109");
            colony.lifeformTech11110 = levels.get("lifeformTech11110");
            colony.lifeformTech11111 = levels.get("lifeformTech11111");
            colony.lifeformTech11112 = levels.get("lifeformTech11112");
            colony.save();
        }
    }


    public void updateFacilities(ColonyEntity colony) {
        BrowserNode technologies = root.findId(TECHNOLOGIES);
        Map<String, Long> levels = readLevels(technologies, colony.is(ColonyType.PLANET)
                ? List.of("roboticsFactory", "shipyard", "researchLaboratory", "allianceDepot", "missileSilo",
                        "naniteFactory", "terraformer", "repairDock")
                : List.of("roboticsFactory", "shipyard", "moonbase", "sensorPhalanx", "jumpGate"));
        colony.roboticsFactory = levels.get("roboticsFactory");
        colony.shipyard = levels.get("shipyard");
        if(colony.is(ColonyType.PLANET)) {
            colony.researchLaboratory = levels.get("researchLaboratory");
            colony.allianceDepot = levels.get("allianceDepot");
            colony.missileSilo = levels.get("missileSilo");
            colony.naniteFactory = levels.get("naniteFactory");
            colony.terraformer = levels.get("terraformer");
            colony.repairDock = levels.get("repairDock");
        } else {
            colony.moonbase = levels.get("moonbase");
            colony.sensorPhalanx = levels.get("sensorPhalanx");
            colony.jumpGate = levels.get("jumpGate");
        }
        colony.save();
    }

    public void updateResourcesProducers(ColonyEntity colony) {
        BrowserNode technologies = root.findId(TECHNOLOGIES);
        Map<String, Long> levels = readLevels(technologies, List.of("metalMine", "crystalMine",
                "deuteriumSynthesizer", "solarPlant", "fusionPlant", "metalStorage",
                "crystalStorage", "deuteriumStorage"));
        Long satellites = getAmount(technologies, "solarSatellite");
        colony.metalMine = levels.get("metalMine");
        colony.crystalMine = levels.get("crystalMine");
        colony.deuteriumSynthesizer = levels.get("deuteriumSynthesizer");
        colony.solarPlant = levels.get("solarPlant");
        colony.fusionPlant = levels.get("fusionPlant");
        colony.solarSatellite = satellites;
        colony.metalStorage = levels.get("metalStorage");
        colony.crystalStorage = levels.get("crystalStorage");
        colony.deuteriumStorage = levels.get("deuteriumStorage");
        colony.save();
    }

    public void updateResearch(PlayerEntity player) {
        BrowserNode technologies = root.findId(TECHNOLOGIES);
        Map<String, Long> levels = readLevels(technologies, List.of("energyTechnology", "laserTechnology",
                "ionTechnology", "hyperspaceTechnology", "plasmaTechnology", "combustionDriveTechnology",
                "impulseDriveTechnology", "hyperspaceDriveTechnology", "espionageTechnology", "computerTechnology",
                "astrophysicsTechnology", "researchNetworkTechnology", "gravitonTechnology", "weaponsTechnology",
                "shieldingTechnology", "armorTechnology"));
        player.energyTechnology = levels.get("energyTechnology");
        player.laserTechnology = levels.get("laserTechnology");
        player.ionTechnology = levels.get("ionTechnology");
        player.hyperspaceTechnology = levels.get("hyperspaceTechnology");
        player.plasmaTechnology = levels.get("plasmaTechnology");
        player.combustionDriveTechnology = levels.get("combustionDriveTechnology");
        player.impulseDriveTechnology = levels.get("impulseDriveTechnology");
        player.hyperspaceDriveTechnology = levels.get("hyperspaceDriveTechnology");
        player.espionageTechnology = levels.get("espionageTechnology");
        player.computerTechnology = levels.get("computerTechnology");
        player.astrophysicsTechnology = levels.get("astrophysicsTechnology");
        player.researchNetworkTechnology = levels.get("researchNetworkTechnology");
        player.gravitonTechnology = levels.get("gravitonTechnology");
        player.weaponsTechnology = levels.get("weaponsTechnology");
        player.shieldingTechnology = levels.get("shieldingTechnology");
        player.armorTechnology = levels.get("armorTechnology");
//        PlayerDAO.getInstance().saveOrUpdate(player);
    }

    private Map<String, Long> readLifeformLevels(BrowserNode element, int firstId) {
        List<String> names = IntStream.rangeClosed(1, 12)
                .mapToObj(index -> "lifeformTech" + (firstId + index))
                .toList();
        return readLevels(element, names);
    }

    private Map<String, Long> readAmounts(BrowserNode element, List<String> names) {
        Map<String, Long> amounts = new LinkedHashMap<>();
        for (String name : names) {
            amounts.put(name, getAmount(element, name));
        }
        return amounts;
    }

    private Map<String, Long> readLevels(BrowserNode element, List<String> names) {
        Map<String, Long> levels = new LinkedHashMap<>();
        for (String name : names) {
            levels.put(name, getLevel(element, name));
        }
        return levels;
    }

    private Long getLevel(BrowserNode element, String name) {
        BrowserNode level = element.findClass(name).findClass("level");
        String text = level.text();
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            String value = level.attribute("data-value");
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException invalid) {
                throw new IllegalStateException("Invalid technology level for " + name, invalid);
            }
        }
    }

    private Long getAmount(BrowserNode element, String name) {
        String amount = element.findClass(name).findClass("amount").text();
        return Long.parseLong(amount.replaceAll("\\D", ""));
    }

}
