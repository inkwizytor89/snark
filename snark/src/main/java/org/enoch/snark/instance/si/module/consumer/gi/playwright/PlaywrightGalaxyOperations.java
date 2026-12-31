package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.snark.db.entity.PlayerEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.model.to.SystemView;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.GalaxyPlayerStatus;
import org.enoch.snark.instance.si.module.consumer.gi.GalaxyOperations;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class PlaywrightGalaxyOperations implements GalaxyOperations {
    private static final int POSITIONS = 15;
    private final PlaywrightSession session;
    private final Page page;
    private SystemView loadedSystem;
    private List<GalaxyPosition> loadedPositions;
    private BrowserActionAttempt loadedAttempt;

    PlaywrightGalaxyOperations(PlaywrightSession session, Page page) {
        this.session = Objects.requireNonNull(session, "session");
        this.page = Objects.requireNonNull(page, "page");
    }

    @Override
    public void updateGalaxy(SystemView system, List<TargetEntity> targets) {
        requirePage();
        loadedSystem = null;
        loadedPositions = null;
        loadedAttempt = null;
        page.locator(".galaxyRow .cellPosition").first().waitFor();
        requireSystem(system);
        List<GalaxyPosition> positions = parse(page.content());
        requireSystem(system);

        for (GalaxyPosition position : positions) {
            if (position.playerCode() == null) continue;
            TargetEntity planet = find(targets, position.position(), ColonyType.PLANET);
            if (planet != null && (planet.player == null || !position.playerCode().equals(planet.player.code))) {
                throw new IllegalStateException("Cannot safely update changed player ownership at position " + position.position());
            }
            TargetEntity moon = find(targets, position.position(), ColonyType.MOON);
            if (position.moon() && moon != null
                    && (moon.player == null || !position.playerCode().equals(moon.player.code))) {
                throw new IllegalStateException("Cannot safely update changed moon ownership at position " + position.position());
            }
        }

        for (GalaxyPosition position : positions) {
            if (position.playerCode() == null) continue;
            TargetEntity existingMoon = find(targets, position.position(), ColonyType.MOON);
            TargetEntity planet = getOrCreate(targets, system, position.position(), ColonyType.PLANET);
            if (planet.player == null) {
                planet.player = position.moon() && existingMoon != null
                        ? existingMoon.player : new PlayerEntity();
            }
            PlayerEntity player = planet.player;
            player.code = position.playerCode();
            player.name = position.playerName();
            player.alliance = position.alliance();
            player.status = position.status();
            player.type = GalaxyPlayerStatus.from(position.status());
            if (position.moon()) {
                getOrCreate(targets, system, position.position(), ColonyType.MOON).player = player;
            }
        }
        loadedSystem = new SystemView(system.galaxy, system.system);
        loadedPositions = List.copyOf(positions);
        loadedAttempt = session.currentCommand();
    }

    @Override
    public void takeAction(Map<Planet, Boolean> positions, Mission mission) {
        requirePage();
        if (loadedSystem == null || loadedPositions == null || loadedAttempt != session.currentCommand()) {
            throw new IllegalStateException("Galaxy data must be loaded before actions");
        }
        if (mission != Mission.SPY) {
            throw new UnsupportedOperationException("Unsupported galaxy mission: " + mission);
        }
        List<Map.Entry<Planet, Boolean>> pending = positions.entrySet().stream()
                .filter(entry -> !Boolean.TRUE.equals(entry.getValue())).toList();
        for (Map.Entry<Planet, Boolean> entry : pending) {
            spyButton(entry.getKey());
        }
        for (Map.Entry<Planet, Boolean> entry : pending) {
            Locator button = spyButton(entry.getKey());
            session.markActionAttempted("galaxy espionage");
            button.click();
            button.locator(".fleetHostile").waitFor(new Locator.WaitForOptions()
                    .setState(WaitForSelectorState.ATTACHED).setTimeout(15_000));
            MessageService.getInstance().put(entry.getKey());
            entry.setValue(true);
        }
    }

    private Locator spyButton(Planet coordinate) {
        requirePage();
        requireSystem(loadedSystem);
        if (coordinate == null || !Objects.equals(coordinate.galaxy, loadedSystem.galaxy)
                || !Objects.equals(coordinate.system, loadedSystem.system)
                || coordinate.position == null
                || (coordinate.type != ColonyType.PLANET && coordinate.type != ColonyType.MOON)) {
            throw new IllegalArgumentException("Invalid galaxy espionage coordinate: " + coordinate);
        }
        GalaxyPosition expected = loadedPositions.stream()
                .filter(position -> position.position() == coordinate.position).findFirst()
                .orElseThrow(() -> new IllegalStateException("Galaxy position is not loaded: " + coordinate));
        if (expected.playerCode() == null || (coordinate.type == ColonyType.MOON && !expected.moon())) {
            throw new IllegalStateException("Galaxy espionage target is not present: " + coordinate);
        }
        Locator row = page.locator("#galaxyRow" + coordinate.position);
        if (row.count() != 1
                || !coordinate.position.toString().equals(row.locator(".cellPosition").innerText().trim())
                || !expected.playerRel().equals(row.locator(".playerName").getAttribute("rel"))) {
            throw new IllegalStateException("Galaxy position changed before espionage: " + coordinate);
        }
        Locator button = row.locator(coordinate.type == ColonyType.MOON ? ".micromoon" : ".microplanet");
        if (button.count() != 1 || button.locator(".fleetHostile").count() != 0) {
            throw new IllegalStateException("Galaxy espionage action is unavailable or already pending: " + coordinate);
        }
        return button;
    }

    private void requirePage() {
        session.requireActiveCommand();
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

    private void requireSystem(SystemView system) {
        if (system == null || system.galaxy == null || system.system == null
                || !system.galaxy.toString().equals(page.locator("#galaxy_input").inputValue().trim())
                || !system.system.toString().equals(page.locator("#system_input").inputValue().trim())) {
            throw new IllegalStateException("Galaxy page does not show the requested system");
        }
    }

    private static List<GalaxyPosition> parse(String html) {
        if (html == null || html.isBlank()) throw new IllegalStateException("Galaxy page is empty");
        Document document = Jsoup.parse(html);
        List<GalaxyPosition> result = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Element row : document.select(".galaxyRow")) {
            Elements cells = row.select(".cellPosition");
            if (cells.isEmpty()) continue;
            if (cells.size() != 1) throw new IllegalStateException("Invalid galaxy position");
            int position;
            try {
                position = Integer.parseInt(cells.first().text().trim());
            } catch (NumberFormatException exception) {
                throw new IllegalStateException("Invalid galaxy position", exception);
            }
            if (position < 1 || position > POSITIONS || !seen.add(position)) {
                throw new IllegalStateException("Duplicate or invalid galaxy position: " + position);
            }
            Elements players = row.select(".playerName");
            if (players.size() > 1) throw new IllegalStateException("Multiple players at galaxy position " + position);
            if (players.isEmpty()) {
                result.add(new GalaxyPosition(position, null, null, null, null, null, false));
                continue;
            }
            Element player = players.first();
            String rel = player.attr("rel");
            Element alliance = row.selectFirst(".cellAlliance");
            Element playerCell = row.selectFirst(".cellPlayerName");
            if (rel.length() <= 6 || rel.substring(6).isBlank()
                    || player.text().isBlank() || alliance == null || playerCell == null) {
                throw new IllegalStateException("Incomplete player data at galaxy position " + position);
            }
            Element status = playerCell.selectFirst("pre");
            result.add(new GalaxyPosition(position, rel, rel.substring(6), player.text().trim(), alliance.text(),
                    status == null ? "" : status.text(), !row.select(".micromoon").isEmpty()));
        }
        if (seen.size() != POSITIONS) {
            throw new IllegalStateException("Incomplete galaxy positions: " + seen.size());
        }
        return result;
    }

    private static TargetEntity find(List<TargetEntity> targets, int position, ColonyType type) {
        return targets.stream().filter(target -> Objects.equals(target.position, position) && target.type == type)
                .findFirst().orElse(null);
    }

    private static TargetEntity getOrCreate(List<TargetEntity> targets, SystemView system, int position, ColonyType type) {
        TargetEntity target = find(targets, position, type);
        if (target != null) return target;
        Planet coordinate = new Planet(system.galaxy, system.system, position, type);
        target = new TargetEntity(coordinate);
        target.tags = coordinate.toString();
        targets.add(target);
        return target;
    }

    private record GalaxyPosition(int position, String playerRel, String playerCode, String playerName, String alliance,
                                  String status, boolean moon) {
    }
}
