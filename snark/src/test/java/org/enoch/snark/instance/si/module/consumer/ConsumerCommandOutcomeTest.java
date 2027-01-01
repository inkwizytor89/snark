package org.enoch.snark.instance.si.module.consumer;

import org.enoch.snark.action.command.LoadColoniesCommand;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.action.processor.CommandProcessor;
import org.enoch.snark.db.repository.CacheEntryRepository;
import org.enoch.snark.db.repository.ConfigRepository;
import org.enoch.snark.instance.WorkerLifecycle;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionAttempt;
import org.enoch.snark.instance.si.module.consumer.gi.BrowserActionSession;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightGameSession;
import org.enoch.snark.instance.si.module.consumer.gi.playwright.PlaywrightSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enoch.common.type.UrlComponent.OVERVIEW;
import static org.enoch.snark.action.command.status.ExecutionIssue.*;
import static org.enoch.snark.action.command.status.ExecutionStatus.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ConsumerCommandOutcomeTest {
    private final CommandProcessor processor = mock(CommandProcessor.class);
    private final BrowserActionSession actions = mock(BrowserActionSession.class);
    private final PlaywrightGameSession session = mock(PlaywrightGameSession.class);
    private final AtomicReference<BrowserActionAttempt> attempt = new AtomicReference<>();
    private final CommandDeque queue = new CommandDeque();
    private final ConsumerThread consumer = new ConsumerThread(processor, mock(CacheEntryRepository.class),
            mock(WorkerLifecycle.class), mock(ConfigRepository.class),
            mock(PlaywrightSessionFactory.class));

    @BeforeEach
    void setUp() {
        when(session.actions()).thenReturn(actions);
        when(actions.beginCommand()).thenAnswer(invocation -> {
            BrowserActionAttempt next = new BrowserActionAttempt();
            attempt.set(next);
            return next;
        });
        ReflectionTestUtils.setField(consumer, "playwrightSession", session);
        ReflectionTestUtils.setField(consumer, "commandDeque", queue);
    }

    @Test
    void failureBeforeActionRemainsEligibleForRetry() {
        var command = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(command))).thenThrow(new IllegalStateException("before click"));

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(FAILED);
        assertThat(command.getStatus().getIssue()).isEqualTo(OTHER);
        assertThat(queue.peek()).containsExactly(command);
    }

    @Test
    void failureAfterActionIsUnknownAndNeverQueuedAgain() {
        var command = new LoadColoniesCommand();
        command.setNext(new OpenPageCommand(OVERVIEW, null));
        when(processor.execute(eq(actions), eq(command))).thenAnswer(invocation -> {
            attempt.get().mark("fleet dispatch");
            throw new IllegalStateException("commit failed");
        });

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(command.getStatus().getReason()).contains("fleet dispatch");
        assertThat(queue.peek()).isEmpty();
        assertThat(command.getFollowingAction().getCommand().getStatus().getStatus()).isEqualTo(NOT_REGISTERED);
    }

    @Test
    void returnedFailureAfterPartialActionIsUnknown() {
        var command = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(command))).thenAnswer(invocation -> {
            attempt.get().mark("galaxy espionage");
            return RETRY;
        });

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(queue.peek()).isEmpty();
    }

    @Test
    void reportsBothFirstAndLastActionsWhenDiscoveryFailsAfterScanning() {
        var command = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(command))).thenAnswer(invocation -> {
            attempt.get().mark("anomaly scan");
            attempt.get().mark("anomaly discovery");
            throw new IllegalStateException("discovery response missing");
        });

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(command.getStatus().getReason()).contains("anomaly scan", "anomaly discovery");
        assertThat(queue.peek()).isEmpty();
    }

    @Test
    void explicitlyUnknownOutcomeIsNeverRetriedEvenWithoutAnAttemptMarker() {
        var command = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(command))).thenReturn(ACTION_OUTCOME_UNKNOWN);
        doThrow(new IllegalStateException("cleanup failed")).when(actions).endCommand();

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(command.getStatus().getReason()).contains("processor reported an unknown outcome");
        assertThat(queue.peek()).isEmpty();
    }

    @Test
    void successfulActionIsNotMistakenForAnUnknownFailure() {
        var command = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(command))).thenAnswer(invocation -> {
            attempt.get().mark("fleet recall");
            return NO_ISSUE;
        });

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(SUCCESS);
        assertThat(command.getStatus().getIssue()).isEqualTo(NO_ISSUE);
        assertThat(queue.peek()).isEmpty();
    }

    @Test
    void actionStateDoesNotLeakIntoNextCommand() {
        var first = new LoadColoniesCommand();
        var second = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(first))).thenAnswer(invocation -> {
            attempt.get().mark("technology upgrade");
            return NO_ISSUE;
        });
        when(processor.execute(eq(actions), eq(second))).thenReturn(OTHER);

        resolve(first);
        resolve(second);

        assertThat(first.getStatus().getStatus()).isEqualTo(SUCCESS);
        assertThat(second.getStatus().getStatus()).isEqualTo(FAILED);
        assertThat(second.getStatus().getIssue()).isEqualTo(OTHER);
        assertThat(queue.peek()).containsExactly(second);
        verify(processor, times(2)).execute(eq(actions), any());
    }

    @Test
    void cleanupFailureAfterActionIsUnknownAndNeverRetried() {
        var command = new LoadColoniesCommand();
        when(processor.execute(eq(actions), eq(command))).thenAnswer(invocation -> {
            attempt.get().mark("send message");
            return NO_ISSUE;
        });
        doThrow(new IllegalStateException("cleanup failed")).when(actions).endCommand();

        resolve(command);

        assertThat(command.getStatus().getStatus()).isEqualTo(CRASHED);
        assertThat(command.getStatus().getIssue()).isEqualTo(ACTION_OUTCOME_UNKNOWN);
        assertThat(queue.peek()).isEmpty();
    }

    private void resolve(LoadColoniesCommand command) {
        ReflectionTestUtils.invokeMethod(consumer, "resolve", command);
    }
}
