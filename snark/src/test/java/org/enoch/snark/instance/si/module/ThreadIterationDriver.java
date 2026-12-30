package org.enoch.snark.instance.si.module;

public final class ThreadIterationDriver {
    private ThreadIterationDriver() {
    }

    public static void start(AbstractThread thread) {
        thread.startIterationLifecycle();
    }

    public static boolean execute(AbstractThread thread) {
        return thread.executeIteration();
    }

    public static void finish(AbstractThread thread) {
        thread.finishIteration();
    }
}
