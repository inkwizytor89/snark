package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.action.processor.ReadMessageProcessor;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.db.entity.MessageEntity;
import org.enoch.snark.db.entity.TargetEntity;
import org.enoch.snark.db.repository.ColonyRepository;
import org.enoch.snark.db.repository.MessageRepository;
import org.enoch.snark.db.repository.PlayerRepository;
import org.enoch.snark.db.repository.TargetRepository;
import org.enoch.snark.instance.model.to.Planet;
import org.enoch.snark.instance.service.MessageService;
import org.enoch.snark.instance.si.Core;
import org.enoch.snark.instance.si.module.consumer.gi.types.GIUrl;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.common.type.UrlComponent.OVERVIEW;
import static org.enoch.snark.action.command.status.ExecutionIssue.NO_ISSUE;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlaywrightMessageReaderTest {
    @Test
    void storesTheReportPageAndUpdatesItsTarget() {
        BrowserContext context = mock(BrowserContext.class);
        Page page = mock(Page.class);
        when(page.context()).thenReturn(context);
        when(page.url()).thenReturn("https://example.invalid/game?page=messages",
                "https://example.invalid/game?page=report&messageId=42&view=1");
        Locator links = mock(Locator.class);
        Locator link = mock(Locator.class);
        when(page.locator("a[href*='messageId=']")).thenReturn(links);
        when(links.first()).thenReturn(link);
        when(links.nth(0)).thenReturn(link);
        when(links.count()).thenReturn(1);
        when(link.getAttribute("href")).thenReturn("?page=report&messageId=42&view=1");
        Locator titles = mock(Locator.class);
        when(page.locator(".msg_title")).thenReturn(titles);
        when(titles.first()).thenReturn(mock(Locator.class));
        Locator research = mock(Locator.class);
        when(page.locator(".researchSection")).thenReturn(research);
        when(research.first()).thenReturn(mock(Locator.class));
        String html = "<div class='msg_title'>Planet [1:2:3]</div><div class='researchSection'></div>"
                + "<div class='resourceLootInfo'><resource-icon aria-description='Metal 10'></resource-icon>"
                + "<resource-icon aria-description='Crystal 20'></resource-icon>"
                + "<resource-icon aria-description='Deuterium 30'></resource-icon>"
                + "<resource-icon aria-description='Unused 0'></resource-icon>"
                + "<resource-icon aria-description='Unused 0'></resource-icon>"
                + "<resource-icon aria-description='Energy 40'></resource-icon></div>"
                + "<div class='fleetSection'></div><div class='defenseSection'></div>"
                + "<div class='buildingsSection'></div>";
        when(page.content()).thenReturn(html);
        PlaywrightSession session = new PlaywrightSession(mock(Playwright.class), mock(Browser.class), context, page);
        PlaywrightMessageReader reader = new PlaywrightMessageReader(session, page, "https://example.invalid/game");
        GIUrl url = mock(GIUrl.class);
        ColonyEntity colony = new ColonyEntity();
        when(url.openComponent(OVERVIEW, null)).thenReturn(colony);
        MessageRepository messages = mock(MessageRepository.class);
        TargetRepository targets = mock(TargetRepository.class);
        TargetEntity target = new TargetEntity(new Planet(1, 2, 3));
        when(targets.find(any(Planet.class))).thenReturn(Optional.of(target));
        ReadMessageProcessor processor = new ReadMessageProcessor(mock(Core.class), mock(ColonyRepository.class),
                targets, mock(PlayerRepository.class), messages);

        MessageService messageService = mock(MessageService.class);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try (var services = mockStatic(MessageService.class)) {
            services.when(MessageService::getInstance).thenReturn(messageService);
            assertThat(processor.execute(url, reader)).isEqualTo(NO_ISSUE);

            ArgumentCaptor<MessageEntity> saved = ArgumentCaptor.forClass(MessageEntity.class);
            verify(messages).save(saved.capture());
            assertThat(saved.getValue().messageId).isEqualTo(42L);
            assertThat(saved.getValue().content).isEqualTo(html);
            assertThat(target.metal).isEqualTo(10L);
            assertThat(target.crystal).isEqualTo(20L);
            assertThat(target.deuterium).isEqualTo(30L);
            verify(targets).save(target);
            verifyNoInteractions(messageService);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            verify(messageService).release(new Planet(1, 2, 3));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
    }
}
