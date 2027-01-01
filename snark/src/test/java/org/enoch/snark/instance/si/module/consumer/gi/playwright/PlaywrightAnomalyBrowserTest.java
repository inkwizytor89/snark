package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("system")
class PlaywrightAnomalyBrowserTest {
    private static final String SCAN_RESULTS = """
            <div class="scannerResultCard"><button class="discoverButton" onclick="discover(this, 'first')">First</button></div>
            <div class="scannerResultCard"><button class="discoverButton" onclick="discover(this, 'second')">Second</button></div>
            """;

    private enum ScannerCase {
        EMPTY, DISABLED_RESULT, DISABLED_SCAN, WRONG_SOURCE
    }

    @Test
    void scansAndFindsTheNewMissionUsingARealLocalBrowser() throws Exception {
        AtomicBoolean discovered = new AtomicBoolean();
        AtomicReference<String> selection = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/game", exchange -> serve(exchange, discovered, selection, false, false));
        server.start();
        try (PlaywrightSession session = new PlaywrightSessionFactory().create(true)) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/game";
            var actions = session.gameActions(session.page(), base);
            ColonyEntity source = new ColonyEntity();
            source.cp = 12;
            actions.url().openOrion(source, GIUrl.OrionTab.MISSIONS);
            assertThat(actions.anomalies().readStatus(source).occupied()).isEqualTo(1);
            var attempt = actions.beginCommand();
            try {
                var result = actions.anomalyActions().scanAndDiscover(source, actions.url());
                assertThat(result.missionId()).isEqualTo("42");
                assertThat(result.target()).isEqualTo(new Planet(4, 155, 15));
                actions.anomalies().requireUndispatchedMission(source, result.missionId(), result.target());
                assertThat(attempt.wasAttempted()).isTrue();
                assertThat(attempt.action()).isEqualTo("anomaly scan");
                assertThat(attempt.latestAction()).isEqualTo("anomaly discovery");
                assertThat(discovered).isTrue();
                assertThat(selection.get()).isEqualTo("first");
            } finally {
                actions.endCommand();
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectedScanIsNotTreatedAsSuccessfulDiscovery() throws Exception {
        AtomicBoolean discovered = new AtomicBoolean();
        AtomicReference<String> selection = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/game", exchange -> serve(exchange, discovered, selection, true, false));
        server.start();
        try (PlaywrightSession session = new PlaywrightSessionFactory().create(true)) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/game";
            var actions = session.gameActions(session.page(), base);
            ColonyEntity source = new ColonyEntity();
            source.cp = 12;
            actions.url().openOrion(source, GIUrl.OrionTab.MISSIONS);
            var attempt = actions.beginCommand();
            try {
                assertThatThrownBy(() -> actions.anomalyActions().scanAndDiscover(source, actions.url()))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("rejected");
                assertThat(attempt.wasAttempted()).isTrue();
                assertThat(attempt.latestAction()).isEqualTo("anomaly scan");
                assertThat(discovered).isFalse();
            } finally {
                actions.endCommand();
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectedDiscoveryRetainsBothActionAttempts() throws Exception {
        AtomicBoolean discovered = new AtomicBoolean();
        AtomicReference<String> selection = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/game", exchange -> serve(exchange, discovered, selection, false, true));
        server.start();
        try (PlaywrightSession session = new PlaywrightSessionFactory().create(true)) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/game";
            var actions = session.gameActions(session.page(), base);
            ColonyEntity source = new ColonyEntity();
            source.cp = 12;
            actions.url().openOrion(source, GIUrl.OrionTab.MISSIONS);
            var attempt = actions.beginCommand();
            try {
                assertThatThrownBy(() -> actions.anomalyActions().scanAndDiscover(source, actions.url()))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("discovery was rejected");
                assertThat(attempt.action()).isEqualTo("anomaly scan");
                assertThat(attempt.latestAction()).isEqualTo("anomaly discovery");
                assertThat(selection.get()).isEqualTo("first");
                assertThat(discovered).isFalse();
            } finally {
                actions.endCommand();
            }
        } finally {
            server.stop(0);
        }
    }

    @ParameterizedTest
    @EnumSource(ScannerCase.class)
    void refusesEmptyDisabledAndWrongSourceScans(ScannerCase scenario) throws Exception {
        AtomicBoolean discovered = new AtomicBoolean();
        AtomicReference<String> selection = new AtomicReference<>();
        String results = switch (scenario) {
            case EMPTY -> "<span class='noAnomaliesAvailable'>Empty</span>";
            case DISABLED_RESULT -> "<div class='scannerResultCard'><gradient-button disabled>"
                    + "<button class='discoverButton' onclick=\"discover(this, 'first')\">First</button>"
                    + "</gradient-button></div>";
            default -> SCAN_RESULTS;
        };
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/game", exchange -> serve(exchange, discovered, selection, false, false,
                results, scenario == ScannerCase.DISABLED_SCAN, scenario == ScannerCase.WRONG_SOURCE));
        server.start();
        try (PlaywrightSession session = new PlaywrightSessionFactory().create(true)) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/game";
            var actions = session.gameActions(session.page(), base);
            ColonyEntity source = new ColonyEntity();
            source.cp = 12;
            actions.url().openOrion(source, GIUrl.OrionTab.MISSIONS);
            var attempt = actions.beginCommand();
            try {
                String message = switch (scenario) {
                    case EMPTY -> "scan returned no results";
                    case DISABLED_RESULT -> "No scanned anomaly can be discovered";
                    case DISABLED_SCAN -> "scan button is missing, ambiguous or disabled";
                    case WRONG_SOURCE -> "requested source colony";
                };
                assertThatThrownBy(() -> actions.anomalyActions().scanAndDiscover(source, actions.url()))
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining(message);
                boolean scanAttempted = scenario == ScannerCase.EMPTY || scenario == ScannerCase.DISABLED_RESULT;
                assertThat(attempt.wasAttempted()).isEqualTo(scanAttempted);
                assertThat(selection.get()).isNull();
                assertThat(discovered).isFalse();
            } finally {
                actions.endCommand();
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void skipsDisabledResultAndSelectsFirstEligibleResult() throws Exception {
        AtomicBoolean discovered = new AtomicBoolean();
        AtomicReference<String> selection = new AtomicReference<>();
        String results = SCAN_RESULTS.replace("<button class=\"discoverButton\" onclick=\"discover(this, 'first')\">",
                "<button class=\"discoverButton\" disabled onclick=\"discover(this, 'first')\">");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/game", exchange -> serve(exchange, discovered, selection, false, false,
                results, false, false));
        server.start();
        try (PlaywrightSession session = new PlaywrightSessionFactory().create(true)) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/game";
            var actions = session.gameActions(session.page(), base);
            ColonyEntity source = new ColonyEntity();
            source.cp = 12;
            actions.url().openOrion(source, GIUrl.OrionTab.MISSIONS);
            actions.beginCommand();
            try {
                assertThat(actions.anomalyActions().scanAndDiscover(source, actions.url()).missionId())
                        .isEqualTo("42");
                assertThat(selection.get()).isEqualTo("second");
            } finally {
                actions.endCommand();
            }
        } finally {
            server.stop(0);
        }
    }

    private static void serve(HttpExchange exchange, AtomicBoolean discovered, AtomicReference<String> selection,
                              boolean rejectScan, boolean rejectDiscovery) throws IOException {
        serve(exchange, discovered, selection, rejectScan, rejectDiscovery, SCAN_RESULTS, false, false);
    }

    private static void serve(HttpExchange exchange, AtomicBoolean discovered, AtomicReference<String> selection,
                              boolean rejectScan, boolean rejectDiscovery, String scanResults,
                              boolean disabledScan, boolean wrongScannerSource) throws IOException {
        String query = exchange.getRequestURI().getRawQuery();
        String result;
        String type = "text/html";
        if (query.contains("action=performScan")) {
            type = "application/json";
            result = rejectScan ? "{\"status\":\"error\"}" : new ObjectMapper().writeValueAsString(
                    java.util.Map.of("status", "success", "returnAjaxList", scanResults));
        } else if (query.contains("action=activateMission")) {
            for (String part : query.split("&")) {
                if (part.startsWith("selection=")) selection.set(part.substring("selection=".length()));
            }
            if (!rejectDiscovery) discovered.set(true);
            type = "application/json";
            result = rejectDiscovery ? "{\"status\":\"error\"}" : "{\"status\":\"success\"}";
        } else {
            String header = "<div id='planetList'><a class='planetlink active' href='?cp=12'>source</a></div>";
            if (query.contains("tab=scanner")) {
                if (wrongScannerSource) header = header.replace("cp=12", "cp=13");
                result = header + """
                        <gradient-button %s><button class="scanButton" onclick="scan()">Scan</button></gradient-button>
                        <div id="scannerResultHolder"><div class="scannerResultCard"><button class="discoverButton" onclick="discover(this, 'stale')">Old</button></div></div>
                        <script>
                          function scan() {
                            fetch('/game?action=performScan', {method:'POST'}).then(r => r.json()).then(data => {
                              if (data.status === 'success') {
                                const holder = document.querySelector('#scannerResultHolder');
                                holder.insertAdjacentHTML('beforeend', '<span>Loading</span>');
                                setTimeout(() => { holder.innerHTML = data.returnAjaxList; }, 250);
                              }
                            });
                          }
                          function discover(button, selection) {
                            fetch('/game?action=activateMission&selection=' + selection, {method:'POST'}).then(r => r.json()).then(data => {
                              if (data.status === 'success') button.closest('.scannerResultCard').remove();
                            });
                          }
                        </script>
                        """.formatted(disabledScan ? "disabled" : "");
            } else {
                String old = mission("41", "2:4:5");
                String added = discovered.get() ? mission("42", "4:155:15") : "";
                result = header + "<div id='orionMission'><span class='missionLimit'>"
                        + (discovered.get() ? "2" : "1") + " / 4</span>" + old + added + "</div>";
            }
        }
        byte[] body = result.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String mission(String id, String coordinates) {
        return "<div class='anomalyMission' data-space-object-id='" + id + "'>"
                + "<div class='missionRoute'><div class='ownSegment empty'></div></div>"
                + "<a class='nodeCoords'>" + coordinates + "</a>"
                + "<gradient-button><button class='primaryAction' data-ipi-hint='ipiOrionSendFleet'>"
                + "Send fleet</button></gradient-button></div>";
    }
}
