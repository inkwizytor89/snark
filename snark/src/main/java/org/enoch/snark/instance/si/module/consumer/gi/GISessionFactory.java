package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.WorkerLifecycle;
import org.springframework.stereotype.Component;

@Component
public class GISessionFactory {

    public GISession create(String driverPath, WorkerLifecycle workerLifecycle) {
        return new GISession(driverPath, workerLifecycle);
    }
}
