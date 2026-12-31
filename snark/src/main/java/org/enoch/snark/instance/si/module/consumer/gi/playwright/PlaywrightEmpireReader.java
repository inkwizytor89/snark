package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Page;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.si.module.consumer.gi.EmpireReader;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.lang.reflect.Field;
import java.net.URI;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlaywrightEmpireReader implements EmpireReader {
    private static final Pattern COLONY_ID = Pattern.compile("^planet(\\d+)$");
    private static final Pattern COORDINATES = Pattern.compile("^\\[(\\d+):(\\d+):(\\d+)]$");
    private static final Map<Integer, String> RESEARCH_FIELDS = Map.ofEntries(
            Map.entry(106, "espionageTechnology"),
            Map.entry(108, "computerTechnology"),
            Map.entry(109, "weaponsTechnology"),
            Map.entry(110, "shieldingTechnology"),
            Map.entry(111, "armorTechnology"),
            Map.entry(113, "energyTechnology"),
            Map.entry(114, "hyperspaceTechnology"),
            Map.entry(115, "combustionDriveTechnology"),
            Map.entry(117, "impulseDriveTechnology"),
            Map.entry(118, "hyperspaceDriveTechnology"),
            Map.entry(120, "laserTechnology"),
            Map.entry(121, "ionTechnology"),
            Map.entry(122, "plasmaTechnology"),
            Map.entry(124, "astrophysicsTechnology"),
            Map.entry(123, "researchNetworkTechnology"),
            Map.entry(199, "gravitonTechnology"));

    private final PlaywrightSession session;
    private final Page page;
    private final String baseUrl;

    PlaywrightEmpireReader(PlaywrightSession session, Page page, String baseUrl) {
        this.session = Objects.requireNonNull(session, "session");
        this.page = Objects.requireNonNull(page, "page");
        this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
    }

    @Override
    public EmpireSnapshot loadEmpire() {
        requirePage();
        List<ColonyEntity> colonies = new ArrayList<>();
        Map<String, Long> research = null;
        for (ColonyType type : List.of(ColonyType.PLANET, ColonyType.MOON)) {
            String url = empireUrl(type == ColonyType.PLANET ? 0 : 1);
            page.navigate(url);
            page.locator("#empire").waitFor(new com.microsoft.playwright.Locator.WaitForOptions().setTimeout(15_000));
            String html = page.content();
            EmpireSnapshot parsed = parse(html, type);
            colonies.addAll(parsed.colonies());
            if (research == null) {
                research = parsed.research();
            }
        }
        return new EmpireSnapshot(List.copyOf(colonies), Map.copyOf(research));
    }

    static EmpireSnapshot parse(String html, ColonyType type) {
        if (html == null || html.isBlank()) {
            throw new IllegalStateException("Empire page is empty");
        }
        Document document = Jsoup.parse(html);
        Elements headers = document.select("#empire .planetWrapper .planet");
        if (headers.isEmpty()) {
            throw new IllegalStateException("Empire colony list is missing");
        }
        Map<String, Elements> groups = new HashMap<>();
        List<String> categories = new ArrayList<>(List.of("resources", "supply", "station", "defence", "research", "ships"));
        if (type == ColonyType.PLANET) {
            for (int race = 1; race <= 4; race++) {
                categories.add("lifeform" + race + "buildings");
            }
        }
        for (String category : categories) {
            Elements values = document.select("#empire .values." + category);
            if (values.size() != headers.size()) {
                throw new IllegalStateException("Empire category column count is invalid for " + category);
            }
            groups.put(category, values);
        }
        List<ColonyEntity> colonies = new ArrayList<>();
        Map<String, Long> research = Map.of();
        Set<Integer> ids = new HashSet<>();
        for (int index = 0; index < headers.size(); index++) {
            Element header = headers.get(index);
            if (header.hasClass("summary")) {
                continue;
            }
            Matcher idMatch = COLONY_ID.matcher(header.id());
            Element coordinateLink = header.selectFirst(".planetData .coords a[href]");
            if (!idMatch.matches() || coordinateLink == null) {
                throw new IllegalStateException("Empire colony identifier or coordinates are missing");
            }
            int cp = positiveInt(idMatch.group(1), "colony identifier");
            Matcher coordinateMatch = COORDINATES.matcher(coordinateLink.text().trim());
            if (!coordinateMatch.matches()) {
                throw new IllegalStateException("Empire colony coordinates are invalid for cp=" + cp);
            }
            int hrefCp = queryCp(coordinateLink.attr("href"));
            if (cp != hrefCp || !ids.add(cp)) {
                throw new IllegalStateException("Empire colony identifier is inconsistent or duplicated: cp=" + cp);
            }
            Planet planet = new Planet(
                    positiveInt(coordinateMatch.group(1), "galaxy"),
                    positiveInt(coordinateMatch.group(2), "system"),
                    positiveInt(coordinateMatch.group(3), "position"));
            ColonyEntity colony = new ColonyEntity();
            colony.cp = cp;
            colony.galaxy = planet.galaxy;
            colony.system = planet.system;
            colony.position = planet.position;
            colony.type = type;
            readColonyValues(groups, index, colony, type);
            Element energy = header.selectFirst(".energyRow .overmark, .energyRow .undermark");
            if (energy != null) {
                colony.energy = signedNumber(energy.text(), "energy");
            } else if (type == ColonyType.PLANET) {
                throw new IllegalStateException("Empire planet energy is missing for cp=" + cp);
            }
            colonies.add(colony);
            if (research.isEmpty()) {
                research = readResearch(group(groups, "research", index));
            }
        }
        if (colonies.isEmpty()) {
            if (type == ColonyType.MOON && headers.size() == 1 && headers.getFirst().hasClass("summary")) {
                return new EmpireSnapshot(List.of(), Map.of());
            }
            throw new IllegalStateException("Empire page contains no colonies");
        }
        return new EmpireSnapshot(List.copyOf(colonies), research);
    }

    private static void readColonyValues(Map<String, Elements> groups, int index, ColonyEntity colony, ColonyType type) {
        Element resources = group(groups, "resources", index);
        colony.metal = value(resources, "metal");
        colony.crystal = value(resources, "crystal");
        colony.deuterium = value(resources, "deuterium");

        Element supply = group(groups, "supply", index);
        if (type == ColonyType.PLANET) {
            setBuilding(colony, value(supply, 1), value(supply, 2), value(supply, 3),
                    value(supply, 4), value(supply, 12), value(supply, 22), value(supply, 23), value(supply, 24));
        } else {
            colony.metalStorage = value(supply, 22);
            colony.crystalStorage = value(supply, 23);
            colony.deuteriumStorage = value(supply, 24);
        }

        Element station = group(groups, "station", index);
        setFacility(colony, type, station);

        Element defence = group(groups, "defence", index);
        colony.rocketLauncher = value(defence, 401);
        colony.laserCannonLight = value(defence, 402);
        colony.laserCannonHeavy = value(defence, 403);
        colony.gaussCannon = value(defence, 404);
        colony.ionCannon = value(defence, 405);
        colony.plasmaCannon = value(defence, 406);
        colony.shieldDomeSmall = value(defence, 407);
        colony.shieldDomeLarge = value(defence, 408);
        colony.missileInterceptor = value(defence, 502);
        colony.missileInterplanetary = value(defence, 503);

        Element ships = group(groups, "ships", index);
        colony.transporterSmall = value(ships, 202);
        colony.transporterLarge = value(ships, 203);
        colony.colonyShip = value(ships, 208);
        colony.recycler = value(ships, 209);
        colony.espionageProbe = value(ships, 210);
        colony.solarSatellite = value(ships, 212);
        colony.fighterLight = value(ships, 204);
        colony.fighterHeavy = value(ships, 205);
        colony.cruiser = value(ships, 206);
        colony.battleship = value(ships, 207);
        colony.interceptor = value(ships, 215);
        colony.bomber = value(ships, 211);
        colony.destroyer = value(ships, 213);
        colony.deathstar = value(ships, 214);
        colony.reaper = value(ships, 218);
        colony.explorer = value(ships, 219);

        if (type == ColonyType.PLANET) {
            for (int race = 1; race <= 4; race++) {
                int prefix = 10100 + race * 1000;
                Element buildings = group(groups, "lifeform" + race + "buildings", index);
                for (int building = 1; building <= 12; building++) {
                    setLifeformBuilding(colony, prefix + building, value(buildings, prefix + building));
                }
            }
        }
    }

    private static void setBuilding(ColonyEntity colony, long metalMine, long crystalMine,
                                    long deuteriumSynthesizer, long solarPlant, long fusionPlant,
                                    long metalStorage, long crystalStorage, long deuteriumStorage) {
        colony.metalMine = metalMine;
        colony.crystalMine = crystalMine;
        colony.deuteriumSynthesizer = deuteriumSynthesizer;
        colony.solarPlant = solarPlant;
        colony.fusionPlant = fusionPlant;
        colony.metalStorage = metalStorage;
        colony.crystalStorage = crystalStorage;
        colony.deuteriumStorage = deuteriumStorage;
    }

    private static void setFacility(ColonyEntity colony, ColonyType type, Element station) {
        colony.roboticsFactory = value(station, 14);
        colony.shipyard = value(station, 21);
        if (type == ColonyType.PLANET) {
            colony.researchLaboratory = value(station, 31);
            colony.allianceDepot = value(station, 34);
            colony.missileSilo = value(station, 44);
            colony.naniteFactory = value(station, 15);
            colony.terraformer = value(station, 33);
            colony.repairDock = value(station, 36);
        } else {
            colony.moonbase = value(station, 41);
            colony.sensorPhalanx = value(station, 42);
            colony.jumpGate = value(station, 43);
        }
    }

    private static void setLifeformBuilding(ColonyEntity colony, int id, long value) {
        try {
            Field field = colony.getClass().getSuperclass().getField("lifeformTech" + id);
            field.set(colony, value);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("No persisted lifeform building field for id=" + id, exception);
        }
    }

    private static Map<String, Long> readResearch(Element research) {
        Map<String, Long> result = new LinkedHashMap<>();
        RESEARCH_FIELDS.forEach((id, field) -> result.put(field, value(research, id)));
        return Map.copyOf(result);
    }

    private static Element group(Map<String, Elements> groups, String name, int index) {
        return groups.get(name).get(index);
    }

    private static long value(Element group, String className) {
        Element result = null;
        for (Element child : group.children()) {
            if (child.classNames().contains(className)) {
                result = child;
                break;
            }
        }
        if (result == null) {
            throw new IllegalStateException("Empire value is missing: " + group.className() + "/" + className);
        }
        return number(result.text(), className);
    }

    private static long value(Element group, int id) {
        for (Element child : group.children()) {
            if (child.classNames().contains(Integer.toString(id))) {
                return number(child.text(), Integer.toString(id));
            }
        }
        throw new IllegalStateException("Empire value is missing: " + group.className() + "/" + id);
    }

    private static long number(String text, String name) {
        String digits = text.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            throw new IllegalStateException("Empire value is invalid: " + name);
        }
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Empire value is outside the supported range: " + name, exception);
        }
    }

    private static long signedNumber(String text, String name) {
        String number = text.replaceAll("[^0-9-]", "");
        try {
            return Long.parseLong(number);
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Empire value is invalid: " + name, exception);
        }
    }

    private static int positiveInt(String value, String name) {
        try {
            int number = Integer.parseInt(value);
            if (number <= 0) {
                throw new NumberFormatException();
            }
            return number;
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Empire " + name + " is invalid", exception);
        }
    }

    private static int queryCp(String href) {
        try {
            String query = URI.create(href).getRawQuery();
            if (query != null) {
                for (String part : query.split("&")) {
                    if (part.startsWith("cp=")) {
                        return positiveInt(part.substring(3), "linked colony identifier");
                    }
                }
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Empire colony link is invalid", exception);
        }
        throw new IllegalStateException("Empire colony link is missing cp");
    }

    private String empireUrl(int planetType) {
        URI origin = URI.create(baseUrl);
        return origin.resolve("/game/index.php?page=standalone&component=empire&planetType=" + planetType).toString();
    }

    private void requirePage() {
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

}
