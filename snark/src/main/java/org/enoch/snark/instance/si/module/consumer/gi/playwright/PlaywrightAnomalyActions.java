package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyActions;
import org.enoch.snark.instance.si.module.consumer.gi.AnomalyDiscovery;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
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
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlaywrightAnomalyActions implements AnomalyActions {
    private static final double WAIT_MILLIS = 15_000;
    private static final Pattern COORDINATES = Pattern.compile("^\\s*(\\d+)\\s*:\\s*(\\d+)\\s*:\\s*(\\d+)\\s*$");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final PlaywrightSession session;
    private final Page page;

    PlaywrightAnomalyActions(PlaywrightSession session, Page page) {
        this.session = Objects.requireNonNull(session, "session");
        this.page = Objects.requireNonNull(page, "page");
    }

    @Override
    public boolean wasActionAttempted() {
        return session.currentCommand().wasAttempted();
    }

    @Override
    public AnomalyDiscovery scanAndDiscover(ColonyEntity source, GIUrl url) {
        requirePage();
        Set<String> before = missionIds(page.content(), source);
        url.openOrion(source, GIUrl.OrionTab.SCANNER);
        page.locator("#scannerResultHolder").waitFor();
        PlaywrightAnomalyReader.requireSource(Jsoup.parse(page.content()), source);
        Locator scan = uniqueEnabled(page.locator("button.scanButton"), "scan");
        Locator holder = page.locator("#scannerResultHolder");
        if (holder.count() != 1) throw new IllegalStateException("Scanner results are missing or ambiguous");
        page.evaluate("""
                () => {
                    const holder = document.querySelector('#scannerResultHolder');
                    window.__snarkPreviousAnomalyCards = Array.from(holder.querySelectorAll('.scannerResultCard'));
                }
                """);
        try {
            Response scanResponse = page.waitForResponse(response -> isAction(response, "performScan"), () -> {
                session.markActionAttempted("anomaly scan");
                scan.click();
            });
            JsonNode scanResult = requireSuccess(scanResponse, "anomaly scan");
            List<String> expectedButtons = scanButtons(scanResult);
            page.waitForFunction("""
                    expected => {
                        const holder = document.querySelector('#scannerResultHolder');
                        if (!holder || !window.__snarkPreviousAnomalyCards
                            || window.__snarkPreviousAnomalyCards.some(card => holder.contains(card))) return false;
                        const cards = Array.from(holder.querySelectorAll('.scannerResultCard'));
                        return cards.length === expected.length && cards.every((card, index) => {
                            const buttons = card.querySelectorAll('button.discoverButton');
                            return buttons.length === 1 && buttons[0].getAttribute('onclick') === expected[index];
                        });
                    }
                    """, expectedButtons,
                    new Page.WaitForFunctionOptions().setTimeout(WAIT_MILLIS));
        } finally {
            page.evaluate("() => { delete window.__snarkPreviousAnomalyCards; }");
        }

        Locator candidate = chooseFirstResult();
        String selectionId = UUID.randomUUID().toString();
        candidate.evaluate("(element, id) => element.setAttribute('data-snark-anomaly-selection', id)", selectionId);
        Locator selected = page.locator("button.discoverButton[data-snark-anomaly-selection='" + selectionId + "']");
        Response discoveryResponse = page.waitForResponse(response -> isAction(response, "activateMission"), () -> {
            session.markActionAttempted("anomaly discovery");
            selected.click();
        });
        requireSuccess(discoveryResponse, "anomaly discovery");
        selected.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.DETACHED).setTimeout(WAIT_MILLIS));
        url.openOrion(source, GIUrl.OrionTab.MISSIONS);
        page.locator("#orionMission .missionLimit").waitFor();
        return newMission(page.content(), source, before);
    }

    private Locator chooseFirstResult() {
        Locator cards = page.locator("#scannerResultHolder .scannerResultCard");
        if (cards.count() == 0) throw new IllegalStateException("Anomaly scan returned no results");
        for (int i = 0; i < cards.count(); i++) {
            Locator buttons = cards.nth(i).locator("button.discoverButton");
            if (buttons.count() == 1 && enabled(buttons.first())) return buttons.first();
        }
        throw new IllegalStateException("No scanned anomaly can be discovered");
    }

    private static Locator uniqueEnabled(Locator buttons, String name) {
        if (buttons.count() != 1 || !enabled(buttons.first())) {
            throw new IllegalStateException("Anomaly " + name + " button is missing, ambiguous or disabled");
        }
        return buttons.first();
    }

    private static boolean enabled(Locator button) {
        return button.isEnabled() && button.locator("xpath=ancestor::gradient-button[@disabled]").count() == 0;
    }

    private boolean isAction(Response response, String action) {
        if (!"POST".equals(response.request().method())) return false;
        try {
            URI actual = URI.create(response.url());
            URI current = URI.create(page.url());
            if (actual.getUserInfo() != null || !Objects.equals(actual.getScheme(), current.getScheme())
                    || !Objects.equals(actual.getHost(), current.getHost()) || port(actual) != port(current)) {
                return false;
            }
            String query = actual.getRawQuery();
            if (query == null) return false;
            for (String part : query.split("&")) {
                if (part.equals("action=" + action)) return true;
            }
            return false;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }

    static List<String> scanButtons(JsonNode result) {
        JsonNode html = result.get("returnAjaxList");
        if (html == null || !html.isTextual()) {
            throw new IllegalStateException("Anomaly scan returned no result list");
        }
        Document document = Jsoup.parseBodyFragment(html.textValue());
        List<String> buttons = new ArrayList<>();
        for (Element card : document.select(".scannerResultCard")) {
            Elements matches = card.select("button.discoverButton");
            if (matches.size() != 1 || matches.first().attr("onclick").isBlank()) {
                throw new IllegalStateException("Anomaly scan returned an invalid result card");
            }
            buttons.add(matches.first().attr("onclick"));
        }
        if (buttons.isEmpty() && document.select(".noAnomaliesAvailable").isEmpty()) {
            throw new IllegalStateException("Anomaly scan returned an unrecognized empty result");
        }
        return List.copyOf(buttons);
    }

    private static JsonNode requireSuccess(Response response, String action) {
        if (!response.ok()) throw new IllegalStateException(action + " returned HTTP " + response.status());
        try {
            JsonNode result = MAPPER.readTree(response.text());
            if (result == null || !"success".equals(result.path("status").asText())) {
                throw new IllegalStateException(action + " was rejected: " + result);
            }
            return result;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(action + " returned invalid JSON", exception);
        }
    }

    private void requirePage() {
        session.requireActiveCommand();
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

    static Set<String> missionIds(String html, ColonyEntity source) {
        Document document = missionPage(html, source);
        Set<String> ids = new HashSet<>();
        for (Element mission : document.select("#orionMission .anomalyMission")) {
            String id = mission.attr("data-space-object-id");
            if (!id.matches("\\d+") || !ids.add(id)) {
                throw new IllegalStateException("Missing or duplicate anomaly mission identifier");
            }
        }
        return Set.copyOf(ids);
    }

    static AnomalyDiscovery newMission(String html, ColonyEntity source, Set<String> previous) {
        Document document = missionPage(html, source);
        Set<String> current = missionIds(html, source);
        if (!current.containsAll(previous)) {
            throw new IllegalStateException("Existing anomaly missions changed during discovery");
        }
        Set<String> added = new HashSet<>(current);
        added.removeAll(previous);
        if (added.size() != 1) throw new IllegalStateException("Cannot uniquely identify the discovered anomaly");
        String id = added.iterator().next();
        Elements mission = document.select("#orionMission .anomalyMission[data-space-object-id=" + id + "]");
        Elements coordinates = mission.first().select(".nodeCoords");
        if (coordinates.size() != 1) throw new IllegalStateException("Anomaly coordinates are missing or ambiguous");
        Matcher matcher = COORDINATES.matcher(coordinates.first().text());
        if (!matcher.matches()) throw new IllegalStateException("Invalid anomaly coordinates");
        try {
            return new AnomalyDiscovery(id, new Planet(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3))));
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Invalid anomaly coordinates", exception);
        }
    }

    private static Document missionPage(String html, ColonyEntity source) {
        if (html == null || html.isBlank()) throw new IllegalStateException("Anomaly mission page is empty");
        Document document = Jsoup.parse(html);
        PlaywrightAnomalyReader.requireSource(document, source);
        if (document.select("#orionMission .missionLimit").size() != 1) {
            throw new IllegalStateException("Anomaly mission page is incomplete");
        }
        return document;
    }
}
