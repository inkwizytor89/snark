package org.enoch.snark.instance.si;

import org.enoch.common.type.UrlComponent;
import org.enoch.snark.action.command.OpenPageCommand;
import org.enoch.snark.db.entity.ColonyEntity;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class CommandDequeIdleTest {
    @Test
    void rejectsQueuedExecutingAndDelayedCommands() {
        CommandDeque queue = new CommandDeque();
        assertThat(queue.pushIfIdle(command())).isTrue();
        assertThat(queue.pushIfIdle(command())).isFalse();
        var processing = queue.pool();
        assertThat(processing).isNotNull();
        assertThat(queue.pushIfIdle(command())).isFalse();
        queue.pushFailed(processing);
        queue.release();
        assertThat(queue.pushIfIdle(command())).isFalse();
    }

    @Test
    void idleCheckAndEnqueueAreAtomic() throws Exception {
        CommandDeque queue = new CommandDeque();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return queue.pushIfIdle(command());
            });
            var second = executor.submit(() -> {
                start.await();
                return queue.pushIfIdle(command());
            });
            start.countDown();
            assertThat(first.get() ^ second.get()).isTrue();
            assertThat(queue.peek()).hasSize(1);
        }
    }

    private static OpenPageCommand command() {
        return new OpenPageCommand(UrlComponent.OVERVIEW, new ColonyEntity());
    }
}
