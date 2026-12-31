package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Page;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.si.module.consumer.gi.ColonyReader;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlaywrightColonyReader implements ColonyReader {
    private static final Pattern PLANET_ID = Pattern.compile("^planet-(\\d+)$");
    private static final Pattern COORDINATES = Pattern.compile("^\\[\\s*(\\d+)\\s*:\\s*(\\d+)\\s*:\\s*(\\d+)\\s*]$");
    private static final Pattern COLONY_COUNT = Pattern.compile("^\\s*(\\d+)\\s*/\\s*\\d+(?:\\s+.*)?\\s*$");
    private final PlaywrightSession session;
    private final Page gamePage;

    PlaywrightColonyReader(PlaywrightSession session, Page gamePage) {
        this.session = Objects.requireNonNull(session, "session");
        this.gamePage = Objects.requireNonNull(gamePage, "gamePage");
    }

    @Override
    public List<ColonyEntity> loadPlanetList() {
        if (session.context() != gamePage.context()) {
            throw new IllegalArgumentException("Game page does not belong to this session");
        }
        Page page = gamePage;
        page.locator("#planetList").waitFor();
        page.locator("#countColonies").waitFor();
        return parse(page.content());
    }

    static List<ColonyEntity> parse(String html) {
        if (html == null || html.isBlank()) {
            throw new IllegalStateException("Colony page is empty");
        }
        Document document = Jsoup.parse(html);
        Element list = document.getElementById("planetList");
        Element count = document.getElementById("countColonies");
        if (list == null || count == null) {
            throw new IllegalStateException("Colony list or count is missing");
        }
        Matcher countMatch = COLONY_COUNT.matcher(count.text());
        if (!countMatch.matches()) {
            throw new IllegalStateException("Colony count is invalid");
        }
        int expected = parsePositive(countMatch.group(1), "colony count");
        Elements rows = list.children();
        if (expected != rows.size()) {
            throw new IllegalStateException("Incorrect colonies load - expected " + expected + " but was " + rows.size());
        }
        List<ColonyEntity> result = new ArrayList<>();
        Set<Integer> ids = new HashSet<>();
        Set<String> coordinates = new HashSet<>();
        for (Element row : rows) {
            Matcher idMatch = PLANET_ID.matcher(row.id());
            Element coordinateElement = row.selectFirst(".planet-koords");
            if (!idMatch.matches() || coordinateElement == null) {
                throw new IllegalStateException("Colony identifier or coordinates are missing");
            }
            int planetId = parsePositive(idMatch.group(1), "colony identifier");
            Matcher coordinateMatch = COORDINATES.matcher(coordinateElement.text());
            if (!coordinateMatch.matches()) {
                throw new IllegalStateException("Colony coordinates are invalid");
            }
            int galaxy = parsePositive(coordinateMatch.group(1), "galaxy");
            int system = parsePositive(coordinateMatch.group(2), "system");
            int position = parsePositive(coordinateMatch.group(3), "position");
            if (!ids.add(planetId) || !coordinates.add(galaxy + ":" + system + ":" + position)) {
                throw new IllegalStateException("Duplicate colony identifier or coordinates");
            }
            Planet planet = new Planet(galaxy, system, position);
            ColonyEntity colony = colony(planet, ColonyType.PLANET, planetId);
            Elements moons = row.select(".moonlink");
            if (moons.size() > 1) {
                throw new IllegalStateException("Multiple moons for one colony");
            }
            if (!moons.isEmpty()) {
                int moonId = moonId(moons.first().attr("href"));
                if (!ids.add(moonId)) {
                    throw new IllegalStateException("Duplicate colony identifier");
                }
                colony.cpm = moonId;
                ColonyEntity moon = colony(planet, ColonyType.MOON, moonId);
                moon.cpm = planetId;
                result.add(moon);
            }
            result.add(colony);
        }
        return result;
    }

    private static ColonyEntity colony(Planet planet, ColonyType type, int id) {
        ColonyEntity colony = new ColonyEntity();
        colony.galaxy = planet.galaxy;
        colony.system = planet.system;
        colony.position = planet.position;
        colony.type = type;
        colony.cp = id;
        return colony;
    }

    private static int moonId(String href) {
        try {
            String query = URI.create(href).getRawQuery();
            if (query != null) {
                String found = null;
                for (String part : query.split("&")) {
                    if (part.startsWith("cp=")) {
                        if (found != null) {
                            throw new IllegalStateException("Moon link has multiple cp parameters");
                        }
                        found = part.substring(3);
                    }
                }
                if (found != null) {
                    return parsePositive(found, "moon identifier");
                }
            }
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Moon link is invalid", exception);
        }
        throw new IllegalStateException("Moon identifier is missing");
    }

    private static int parsePositive(String value, String name) {
        int number = parsePositiveOrZero(value, name);
        if (number == 0) {
            throw new IllegalStateException("Invalid " + name);
        }
        return number;
    }

    private static int parsePositiveOrZero(String value, String name) {
        try {
            if (!value.matches("\\d+")) {
                throw new NumberFormatException();
            }
            return Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Invalid " + name, exception);
        }
    }
}
