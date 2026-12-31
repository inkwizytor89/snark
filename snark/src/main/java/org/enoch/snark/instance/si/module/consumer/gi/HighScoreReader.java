package org.enoch.snark.instance.si.module.consumer.gi;

import org.enoch.snark.instance.model.to.HighScorePosition;

import java.util.List;
import java.util.Map;

public interface HighScoreReader {
    String POINTS_AREA = "points";
    String ECONOMY_AREA = "economy";
    String FLEET_AREA = "fleet";

    Map<String, HighScorePosition> read(List<String> areas, int maxPages);
}
