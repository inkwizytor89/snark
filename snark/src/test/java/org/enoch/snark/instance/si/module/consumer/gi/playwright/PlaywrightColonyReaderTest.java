package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.processor.LoadColoniesProcessor;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.FleetRepository;
import org.enoch.snark.expression.ExpressionService;
import org.enoch.snark.instance.model.types.ColonyType;
import org.enoch.snark.instance.si.Core;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightColonyReaderTest {
    private static final String HTML = """
            <div id="countColonies"><p><span>1/12</span> Planety</p></div>
            <div id="planetList">
              <div id="planet-11">
                <span class="planet-koords">[1:2:3]</span>
                <a class="moonlink" href="/game?cp=22&amp;page=overview"></a>
              </div>
            </div>
            """;

    @Test
    void parsesLinkedPlanetAndMoonFromSnapshot() {
        List<ColonyEntity> colonies = PlaywrightColonyReader.parse(HTML);

        assertThat(colonies).hasSize(2);
        assertThat(colonies.get(0).type).isEqualTo(ColonyType.MOON);
        assertThat(colonies.get(0).cp).isEqualTo(22);
        assertThat(colonies.get(0).cpm).isEqualTo(11);
        assertThat(colonies.get(1).type).isEqualTo(ColonyType.PLANET);
        assertThat(colonies.get(1).cp).isEqualTo(11);
        assertThat(colonies.get(1).cpm).isEqualTo(22);
        assertThat(colonies).allSatisfy(colony -> {
            assertThat(colony.galaxy).isEqualTo(1);
            assertThat(colony.system).isEqualTo(2);
            assertThat(colony.position).isEqualTo(3);
        });
    }

    @Test
    void parsesPlanetWithoutMoon() {
        List<ColonyEntity> colonies = PlaywrightColonyReader.parse(
                HTML.replace("<a class=\"moonlink\" href=\"/game?cp=22&amp;page=overview\"></a>", ""));
        assertThat(colonies).singleElement().satisfies(colony -> {
            assertThat(colony.type).isEqualTo(ColonyType.PLANET);
            assertThat(colony.cp).isEqualTo(11);
            assertThat(colony.cpm).isNull();
        });
    }

    @Test
    void rejectsIncompleteOrInconsistentSnapshots() {
        for (String invalid : List.of(
                HTML.replace("1/12", "2/12"),
                HTML.replace("1/12", "0/12").replace("planet-11", "other"),
                HTML.replace("cp=22", "cp=11"),
                HTML.replace("cp=22", "cp=22&amp;cp=23"),
                HTML.replace("[1:2:3]", "bad"),
                HTML.replace("planet-11", "planet-invalid"),
                HTML.replace("planetList", "missing"))) {
            assertThatThrownBy(() -> PlaywrightColonyReader.parse(invalid))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void readsPageAndPassesColoniesToExistingProcessor() {
        Page page = mock(Page.class);
        Locator list = mock(Locator.class);
        Locator count = mock(Locator.class);
        when(page.locator("#planetList")).thenReturn(list);
        when(page.locator("#countColonies")).thenReturn(count);
        when(page.content()).thenReturn(HTML);
        BrowserContext context = mock(BrowserContext.class);
        when(page.context()).thenReturn(context);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class),
                mock(Browser.class), context, mock(Page.class));
        ColonyRepository repository = mock(ColonyRepository.class);
        FleetRepository fleets = mock(FleetRepository.class);
        ExpressionService expressions = mock(ExpressionService.class);
        Core core = mock(Core.class);
        when(repository.findAll()).thenReturn(List.of());
        LoadColoniesProcessor processor = new LoadColoniesProcessor(core, repository, fleets, expressions);
        ColonyEntity previous = Core.getLastVisited();
        Core.setLastVisited(new ColonyEntity());
        try {
            assertThat(processor.execute(new PlaywrightColonyReader(session, page), new LoadColoniesCommand()))
                    .isEqualTo(ExecutionIssue.NO_ISSUE);
            verify(list).waitFor();
            verify(count).waitFor();
            verify(repository, times(2)).save(any(ColonyEntity.class));
            verify(expressions, times(2)).invalidateAll();
            verify(core, times(9)).push(any());
            verifyNoInteractions(fleets);
        } finally {
            Core.setLastVisited(previous);
        }
    }

    @Test
    void readFailureDoesNotAlterStoredColonies() {
        Page page = mock(Page.class);
        when(page.locator(anyString())).thenReturn(mock(Locator.class));
        when(page.content()).thenReturn(HTML.replace("1/12", "2/12"));
        BrowserContext context = mock(BrowserContext.class);
        when(page.context()).thenReturn(context);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class),
                mock(Browser.class), context, mock(Page.class));
        ColonyRepository repository = mock(ColonyRepository.class);
        FleetRepository fleets = mock(FleetRepository.class);
        ExpressionService expressions = mock(ExpressionService.class);
        Core core = mock(Core.class);

        assertThat(new LoadColoniesProcessor(core, repository, fleets, expressions)
                .execute(new PlaywrightColonyReader(session, page), new LoadColoniesCommand())).isEqualTo(ExecutionIssue.OTHER);

        verifyNoInteractions(repository, fleets, expressions, core);
    }

    @Test
    void repositoryFailurePropagatesInsteadOfReturningAnIssue() {
        Page page = mock(Page.class);
        BrowserContext context = mock(BrowserContext.class);
        when(page.context()).thenReturn(context);
        when(page.locator(anyString())).thenReturn(mock(Locator.class));
        when(page.content()).thenReturn(HTML);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class),
                mock(Browser.class), context, mock(Page.class));
        ColonyRepository repository = mock(ColonyRepository.class);
        when(repository.findAll()).thenReturn(List.of());
        when(repository.save(any(ColonyEntity.class))).thenThrow(new IllegalStateException("database failure"));
        LoadColoniesProcessor processor = new LoadColoniesProcessor(mock(Core.class), repository,
                mock(FleetRepository.class), mock(ExpressionService.class));

        assertThatThrownBy(() -> processor.execute(new PlaywrightColonyReader(session, page), new LoadColoniesCommand()))
                .isInstanceOf(IllegalStateException.class).hasMessage("database failure");
    }

    @Test
    void rejectsPageFromAnotherSession() {
        Page page = mock(Page.class);
        when(page.context()).thenReturn(mock(BrowserContext.class));
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class),
                mock(Browser.class), mock(BrowserContext.class), mock(Page.class));

        assertThatThrownBy(() -> new PlaywrightColonyReader(session, page).loadPlanetList())
                .isInstanceOf(IllegalArgumentException.class);
        verify(page, never()).content();
    }
}
