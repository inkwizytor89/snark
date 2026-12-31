package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.enoch.snark.instance.model.to.HighScorePosition;
import org.enoch.snark.instance.si.module.consumer.gi.HighScoreReader;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class PlaywrightHighScoreReader implements HighScoreReader {
    private final PlaywrightSession session;
    private final Page page;
    private final GIUrl url;

    PlaywrightHighScoreReader(PlaywrightSession session, Page page, GIUrl url) {
        this.session = Objects.requireNonNull(session, "session");
        this.page = Objects.requireNonNull(page, "page");
        this.url = Objects.requireNonNull(url, "url");
    }

    @Override
    public Map<String, HighScorePosition> read(List<String> areas, int maxPages) {
        requirePage();
        Objects.requireNonNull(areas, "areas");
        if (maxPages < 1 || areas.isEmpty()) throw new IllegalArgumentException("High score pages and areas are required");
        Set<String> requested = new HashSet<>();
        for (String area : areas) {
            if (!Set.of(POINTS_AREA, ECONOMY_AREA, FLEET_AREA).contains(area) || !requested.add(area)) {
                throw new IllegalArgumentException("Invalid or duplicate high score area: " + area);
            }
        }
        Map<String, HighScorePosition> result = new LinkedHashMap<>();
        for (int site = 1; site <= maxPages; site++) {
            url.openHighScore(Integer.toString(site));
            for (String area : areas) {
                requirePage();
                Locator button = page.locator("#typeButtons").locator("#" + area);
                button.click();
                page.locator("#ranks tr").first().waitFor(new Locator.WaitForOptions().setTimeout(15_000));
                if (!isSelected(button)) {
                    throw new IllegalStateException("High score area selection is not confirmed: " + area);
                }
                String html = page.content();
                if (!isSelected(button)) {
                    throw new IllegalStateException("High score area changed while reading");
                }
                List<Score> scores = parse(html, area);
                for (Score score : scores) {
                    HighScorePosition position = result.computeIfAbsent(score.code(), HighScorePosition::new);
                    switch (area) {
                        case POINTS_AREA -> {
                            position.points = score.value();
                            position.name = score.name();
                        }
                        case ECONOMY_AREA -> position.economy = score.value();
                        case FLEET_AREA -> position.fleet = score.value();
                        default -> throw new IllegalStateException("Unexpected high score area: " + area);
                    }
                }
            }
        }
        return result;
    }

    private static boolean isSelected(Locator button) {
        String classes = button.getAttribute("class");
        return classes != null && List.of(classes.split("\\s+")).contains("selected");
    }

    private static List<Score> parse(String html, String area) {
        if (html == null || html.isBlank()) throw new IllegalStateException("High score page is empty");
        Document document = Jsoup.parse(html);
        Element ranks = document.getElementById("ranks");
        if (ranks == null) throw new IllegalStateException("High score table is missing");
        Elements rows = ranks.select("tr");
        List<Score> result = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        for (Element row : rows) {
            if (row.classNames().contains("rank") || row.id().length() <= 8) continue;
            String code = row.id().substring(8);
            Element score = row.selectFirst(".score");
            Element name = row.selectFirst(".playername");
            if (code.isBlank() || !codes.add(code) || score == null
                    || (POINTS_AREA.equals(area) && (name == null || name.text().isBlank()))) {
                throw new IllegalStateException("Invalid high score row");
            }
            String number = score.text().replace(".", "").trim();
            if (!number.matches("\\d+")) throw new IllegalStateException("Invalid high score value");
            try {
                result.add(new Score(code, Long.parseLong(number), name == null ? null : name.text()));
            } catch (NumberFormatException exception) {
                throw new IllegalStateException("Invalid high score value", exception);
            }
        }
        if (result.isEmpty()) throw new IllegalStateException("No high score positions were loaded");
        return result;
    }

    private void requirePage() {
        if (session.context() != page.context() || page.isClosed()) {
            throw new IllegalStateException("Game page is unavailable for this session");
        }
    }

    private record Score(String code, long value, String name) {
    }
}
