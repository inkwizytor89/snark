package org.enoch.snark.instance.si.module.anomaly;

import org.enoch.common.config.ThreadDefinition;
import org.enoch.snark.instance.service.Navigator;
import org.enoch.snark.instance.si.module.AbstractThread;

public class AnomalyThread extends AbstractThread {

    public static final String threadType = AnomalyDefinition.THREAD_TYPE;

    @Override
    protected void onStep() {
        if(!isAnomalySlotAvailable()) return;
        if(!noWaitingCommends()) return;
        sendAnomalyCommend();
    }

    private boolean isAnomalySlotAvailable() {
        return Navigator.isAnomalyFreeSlot();
    }

    private boolean noWaitingCommends() {
        return !container.anyNotProcessed();
    }

    private void sendAnomalyCommend() {

    }

    @Override
    public ThreadDefinition threadConfiguration(String thread, String module) {
        return new AnomalyDefinition().threadConfiguration(thread, module);
    }
}
