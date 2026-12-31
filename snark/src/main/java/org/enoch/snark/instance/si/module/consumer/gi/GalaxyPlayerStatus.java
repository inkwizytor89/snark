package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.TargetEntity;

public final class GalaxyPlayerStatus {
    private GalaxyPlayerStatus() {
    }

    public static String from(String status) {
        if (status.contains("A")) return TargetEntity.ADMIN;
        if (status.contains("u")) return TargetEntity.ABSENCE;
        if (status.contains("i") || status.contains("I")) return TargetEntity.IN_ACTIVE;
        if (status.contains("s")) return TargetEntity.WEAK;
        return TargetEntity.NORMAL;
    }
}
