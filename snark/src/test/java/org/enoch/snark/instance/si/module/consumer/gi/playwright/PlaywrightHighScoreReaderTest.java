package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.instance.model.to.HighScorePosition;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.snark.instance.si.module.consumer.gi.HighScoreReader.POINTS_AREA;
import static org.mockito.Mockito.*;

class PlaywrightHighScoreReaderTest {
    @Test
    void readsOneRankingPage() {
        BrowserContext context = mock(BrowserContext.class);
        Page page = mock(Page.class);
        when(page.context()).thenReturn(context);
        Locator buttons = mock(Locator.class);
        Locator points = mock(Locator.class);
        when(page.locator("#typeButtons")).thenReturn(buttons);
        when(buttons.locator("#points")).thenReturn(points);
        when(points.getAttribute("class")).thenReturn("selected");
        Locator rows = mock(Locator.class);
        when(page.locator("#ranks tr")).thenReturn(rows);
        when(rows.first()).thenReturn(mock(Locator.class));
        when(page.content()).thenReturn("<table id='ranks'><tr id='player__123'>"
                + "<td class='playername'>Player</td><td class='score'>1.234</td></tr></table>");
        GIUrl url = mock(GIUrl.class);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class), mock(Browser.class), context, page);

        Map<String, HighScorePosition> result = new PlaywrightHighScoreReader(session, page, url)
                .read(List.of(POINTS_AREA), 1);

        assertThat(result).containsOnlyKeys("123");
        assertThat(result.get("123").name).isEqualTo("Player");
        assertThat(result.get("123").points).isEqualTo(1234L);
        verify(url).openHighScore("1");
        verify(points).click();
    }
}
