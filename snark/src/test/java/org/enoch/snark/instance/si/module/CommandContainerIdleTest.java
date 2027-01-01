package org.enoch.snark.instance.si.module;

import org.enoch.common.type.UrlComponent;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.enoch.snark.instance.si.CommandDeque;
import org.enoch.snark.instance.si.Core;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CommandContainerIdleTest {
    @Test
    void simultaneousOwnersCannotBothReserveTheIdleQueue() throws Exception {
        Core core = mock(Core.class);
        CommandDeque queue = new CommandDeque();
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        CommandContainer first = new CommandContainer();
        CommandContainer second = new CommandContainer();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> {
                start.await();
                return first.pushIfIdle(core, command());
            });
            var two = executor.submit(() -> {
                start.await();
                return second.pushIfIdle(core, command());
            });
            start.countDown();
            assertThat(one.get() ^ two.get()).isTrue();
            assertThat(queue.peek()).hasSize(1);
            assertThat(first.peek().size() + second.peek().size()).isEqualTo(1);
        }
    }

    @Test
    void tracksAcceptedCommandsAndRetainsLastResultWhenQueueRejectsReplacement() {
        Core core = mock(Core.class);
        CommandDeque queue = new CommandDeque();
        when(core.pushIfIdle(any())).thenAnswer(invocation -> queue.pushIfIdle(invocation.getArgument(0)));
        CommandContainer container = new CommandContainer();
        OpenPageCommand first = command();

        assertThat(container.pushIfIdle(core, first)).isTrue();
        assertThat(container.peek()).containsExactly(first);
        assertThat(container.anyNotProcessed()).isTrue();
        assertThat(queue.pool()).isSameAs(first);
        first.getStatus().setSuccess();
        queue.release();

        assertThat(queue.pushIfIdle(command())).isTrue();
        OpenPageCommand rejected = command();
        assertThat(container.pushIfIdle(core, rejected)).isFalse();
        assertThat(container.peek()).containsExactly(first);
        assertThat(container.anyNotProcessed()).isFalse();

        queue.pool();
        queue.release();
        assertThat(container.pushIfIdle(core, rejected)).isTrue();
        assertThat(container.peek()).containsExactly(rejected);
        assertThat(queue.peek()).containsExactly(rejected);
    }

    @Test
    void neverEnqueuesAnotherCommandWhileTheContainerHasAnUnfinishedCommand() {
        Core core = mock(Core.class);
        when(core.pushIfIdle(any())).thenReturn(true);
        CommandContainer container = new CommandContainer();
        OpenPageCommand first = command();

        assertThat(container.pushIfIdle(core, first)).isTrue();
        assertThat(container.pushIfIdle(core, command())).isFalse();
        assertThat(container.peek()).containsExactly(first);
        verify(core, times(1)).pushIfIdle(any());
    }

    private static OpenPageCommand command() {
        return new OpenPageCommand(UrlComponent.OVERVIEW, new ColonyEntity());
    }
}
