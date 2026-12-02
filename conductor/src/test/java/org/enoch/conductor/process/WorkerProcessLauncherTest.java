package org.enoch.conductor.process;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WorkerProcessLauncherTest {

    @Test
    void managerWebSocketUrlUsesConductorPort() {
        assertEquals("ws://localhost:8081/ws", WorkerProcessLauncher.managerWebSocketUrl(8081));
    }
}
