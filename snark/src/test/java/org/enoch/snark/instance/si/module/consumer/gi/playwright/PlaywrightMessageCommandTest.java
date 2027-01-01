package org.enoch.snark.instance.si.module.consumer.gi.playwright;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import org.enoch.snark.action.command.SendMessageToPlayerCommand;
import org.enoch.snark.action.command.status.ExecutionIssue;
import org.enoch.snark.action.processor.*;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.consumer.CommandExecution;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.enoch.snark.action.command.status.ExecutionIssue.ACTION_OUTCOME_UNKNOWN;
import static org.enoch.snark.action.command.status.ExecutionIssue.OTHER;
import static org.enoch.snark.action.command.status.ExecutionStatus.CRASHED;
import static org.enoch.snark.action.command.status.ExecutionStatus.FAILED;
import static org.enoch.snark.action.command.status.ExecutionStatus.SUCCESS;
import static org.mockito.Mockito.*;

class PlaywrightMessageCommandTest {
    private final BrowserContext context = mock(BrowserContext.class);
    private final Page game = mock(Page.class);
    private final PlaywrightSession session = new PlaywrightSession(
            mock(Playwright.class), mock(Browser.class), context, mock(Page.class));
    private final Locator input = mock(Locator.class);
    private final Locator send = mock(Locator.class);
    private final CommandDeque queue = new CommandDeque();
    private final SendMessageToPlayerCommand command =
            new SendMessageToPlayerCommand("http://127.0.0.1/message", "synthetic message");
    private BrowserActionSession actions;

    @BeforeEach
    void setUp() {
        when(game.context()).thenReturn(context);
        when(game.locator("textarea[name='text']")).thenReturn(input);
        when(game.locator("a[class='btn_blue fright send_new_msg']")).thenReturn(send);
        actions = session.gameActions(game, "http://127.0.0.1/game");
    }

    private CommandProcessor dispatcher() {
        return new CommandProcessor(mock(BuildProcessor.class), mock(OpenPageProcessor.class),
                mock(GalaxyAnalyzeProcessor.class), mock(LoadColoniesProcessor.class),
                mock(EmpireProcessor.class),
                mock(ReadMessageProcessor.class), mock(RecallProcessor.class),
                new SendMessageToPlayerProcessor(), mock(UpdateFleetEventsProcessor.class),
                mock(UpdateResearchProcessor.class), mock(FleetSendProcessor.class), mock(UpdateAnomalyStatusProcessor.class),
                mock(PrepareAnomalyProcessor.class));
    }

    @Test
    void executesMessageAndResolvesSuccessfulCommand() {
        CommandExecution.resolve(command, actions, dispatcher(), queue);

        assertThat(command.getStatus().getStatus()).isEqualTo(SUCCESS);
        assertThat(queue.peek()).isEmpty();
        var order = inOrder(game, input, send);
        order.verify(game).navigate("http://127.0.0.1/message");
        order.verify(game).locator("textarea[name='text']");
        order.verify(input).fill("synthetic message");
        order.verify(game).locator("a[class='btn_blue fright send_new_msg']");
        order.verify(send).click();
        assertThatThrownBy(actions::requireActiveCommand).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void failureBeforeClickIsEligibleForRetry() {
        doThrow(new IllegalStateException("input failed")).when(input).fill(anyString());

        CommandExecution.resolve(command, actions, dispatcher(), queue);

        assertThat(command.getStatus().getStatus()).isEqualTo(FAILED);
        assertThat(command.getStatus().getIssue()).isEqualTo(OTHER);
        assertThat(queue.peek()).containsExactly(command);
        verify(send, never()).click();
    }

    @Test
    void failureDuringClickIsNotRetried() {
        doThrow(new IllegalStateException("click failed")).when(send).click();

        CommandExecution.resolve(command, actions, dispatcher(), queue);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(command.getStatus().getReason()).contains("send message");
        assertThat(queue.peek()).isEmpty();
    }

    @Test
    void messageIsMarkedBeforeClickCanFail() {
        var attempt = actions.beginCommand();
        doAnswer(invocation -> {
            assertThat(attempt.action()).isEqualTo("send message");
            throw new IllegalStateException("click failed");
        }).when(send).click();

        assertThatThrownBy(() -> new SendMessageToPlayerProcessor().execute(actions.messages(), command))
                .isInstanceOf(IllegalStateException.class).hasMessage("click failed");
        assertThat(attempt.wasAttempted()).isTrue();
        actions.endCommand();
    }

    @Test
    void failureAfterProcessorReturnIsStillTreatedAsUnknown() {
        CommandProcessor realDispatcher = dispatcher();
        CommandProcessor transactionProxy = mock(CommandProcessor.class);
        when(transactionProxy.execute(actions, command)).thenAnswer(invocation -> {
            assertThat(realDispatcher.execute(actions, command)).isEqualTo(ExecutionIssue.NO_ISSUE);
            throw new IllegalStateException("commit failed");
        });

        CommandExecution.resolve(command, actions, transactionProxy, queue);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(queue.peek()).isEmpty();
        verify(send).click();
    }
}
