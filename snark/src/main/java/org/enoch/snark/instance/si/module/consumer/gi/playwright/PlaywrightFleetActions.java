package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.common.DateUtil;
import org.enoch.common.type.Ship;
import org.enoch.snark.action.command.SendCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.db.entity.FleetEntity;
import org.enoch.snark.instance.model.exception.ShipDoNotExists;
import org.enoch.snark.instance.model.to.Resources;
import org.enoch.snark.instance.model.to.ShipsMap;
import org.enoch.snark.instance.si.module.consumer.gi.FleetActions;
import org.enoch.snark.instance.si.module.consumer.gi.FleetDuration;
import org.enoch.snark.instance.si.module.consumer.gi.types.Mission;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Objects;

import static org.enoch.snark.action.command.status.ExecutionIssue.*;
import static org.enoch.snark.instance.model.to.ShipsMap.ALL_SHIPS;
import static org.enoch.snark.instance.model.uc.ResourceUC.*;

final class PlaywrightFleetActions implements FleetActions {
    private static final double WAIT_MILLIS = 15_000;
    private final PlaywrightSession session;
    private final Page game;

    PlaywrightFleetActions(PlaywrightSession session, Page game) {
        this.session = Objects.requireNonNull(session, "session");
        this.game = Objects.requireNonNull(game, "game");
    }

    private void requirePage() {
        session.requireActiveCommand();
        if (session.context() != game.context() || game.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

    @Override
    public ShipsMap selectShips(ShipsMap ships) {
        requirePage();
        if (ALL_SHIPS.equals(ships)) {
            game.locator("#sendall").click();
            return ALL_SHIPS;
        }
        ShipsMap taken = new ShipsMap();
        for (Map.Entry<Ship, Long> entry : ships.entrySet()) {
            Locator input = game.locator("input[name='" + entry.getKey().name() + "']");
            input.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(WAIT_MILLIS));
            if (!input.isEnabled()) throw new ShipDoNotExists("Missing ships " + entry.getKey().name());
            input.fill(entry.getValue().toString());
            taken.put(entry.getKey(), entry.getValue());
        }
        return taken;
    }

    @Override
    public boolean hasSelectedShips(ShipsMap ships) {
        requirePage();
        for (Map.Entry<Ship, Long> entry : ships.entrySet()) {
            Locator input = game.locator("input[name='" + entry.getKey().name() + "']");
            if (!input.isEnabled() || !entry.getValue().toString().equals(input.inputValue())) return false;
        }
        return true;
    }

    @Override
    public void next() {
        requirePage();
        game.locator("#fleet1 .planet-header").click();
        Locator button = game.locator("#continueToFleet2");
        String classes = button.getAttribute("class");
        if ("continue off".equals(classes)) throw new ShipDoNotExists("Can not select ships");
        button.click();
    }

    @Override
    public void setSpeed(Long speed) {
        requirePage();
        if (speed == null) return;
        if (speed < 10 || speed > 100 || speed % 10 != 0) {
            throw new IllegalArgumentException("Invalid fleet speed: " + speed);
        }
        game.locator(".steps .step").nth((int) (speed / 10 - 1)).click();
    }

    @Override
    public void fixDoNotWorkingDefaults(SendCommand command) {
        requirePage();
        if (Mission.SPY.equals(command.getMission()) && command.getTarget().getPlanet().position == 16) {
            game.locator("#missionButton6").click();
        }
    }

    @Override
    public void setNewResources(SendCommand command) {
        requirePage();
        Resources requested = command.getResources();
        if (isNothingOrNull(requested)) return;
        if (isEverything(requested) && isNothingOrNull(command.getLeaveResources())) {
            game.locator("#allresources img").click();
            return;
        }
        String consumption = game.locator("#consumption").innerText().trim().split("\\s+")[0].replace(".", "");
        Resources leave = new Resources(0, 0, Long.parseLong(consumption)).plus(command.getLeaveResources());
        Resources transport = toTransport(command.getSource(), requested, leave);
        if (transport == null) throw new IllegalStateException("Not enough resources for the fleet dispatch");
        game.locator("#deuterium").fill(transport.deuterium.toString());
        game.locator("#crystal").fill(transport.crystal.toString());
        game.locator("#metal").fill(transport.metal.toString());
    }

    @Override
    public long parseDurationSeconds() {
        requirePage();
        return FleetDuration.parseSeconds(game.locator("#duration").innerText());
    }

    @Override
    public LocalDateTime parseFleetVisited() {
        return parseDate("arrivalTime");
    }

    @Override
    public LocalDateTime parseFleetBack() {
        return parseDate("returnTime");
    }

    private LocalDateTime parseDate(String id) {
        requirePage();
        return DateUtil.parseToLocalDateTime(game.locator("#" + id).innerText());
    }

    @Override
    public ExecutionIssue sendFleet(FleetEntity fleet) {
        requirePage();
        if (game.locator(".status_abbr_noob").count() != 0) return TO_WEAK_PLAYER;
        game.locator("#missionButton" + fleet.mission.getValue()).click();
        Locator enabledSend = game.locator("#sendFleet[class*='on']");
        try {
            enabledSend.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(2_000));
        } catch (TimeoutError timeout) {
            return CAN_NOT_SENT;
        }
        session.markActionAttempted("fleet dispatch");
        enabledSend.click();
        Locator decision = game.locator("#errorBoxDecision");
        try {
            decision.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(1_000));
        } catch (TimeoutError timeout) {
            return NO_ISSUE;
        }
        if (Mission.COLONIZATION.equals(fleet.mission)) {
            game.locator("#errorBoxDecisionYes").click();
            return NO_ISSUE;
        }
        return TO_STRONG_PLAYER;
    }
}
