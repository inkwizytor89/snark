package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.db.entity.TargetEntity;

import java.util.List;

public interface MessageReader {
    List<String> links();
    Report read(String link);

    record Report(String content, TargetEntity target) {
    }
}
