package org.enoch.snark.action.command;

import org.enoch.snark.instance.si.module.consumer.gi.HighScoreReader;

import java.util.Arrays;
import java.util.List;

import static org.enoch.snark.db.entity.CacheEntryEntity.HIGH_SCORE;
import static org.enoch.snark.instance.si.module.consumer.gi.HighScoreReader.*;

public class UpdateHighScoreCommand extends AbstractCommand {

    private List<String> areasToCheck;
    private Integer maxPages;

    public UpdateHighScoreCommand(Integer maxPages) {
        this(Arrays.asList(POINTS_AREA, ECONOMY_AREA, FLEET_AREA), maxPages);
    }

    public UpdateHighScoreCommand(List<String> areasToCheck, Integer maxPages) {
        super();
        this.areasToCheck = areasToCheck;
        this.maxPages = maxPages;
        this.hash(HIGH_SCORE);
    }

    public List<String> getAreas() {
        return List.copyOf(areasToCheck);
    }

    public boolean execute() {
        throw new UnsupportedOperationException("High score command has no dispatcher");
    }

    public boolean execute(HighScoreReader reader) {
        reader.read(getAreas(), maxPages).values().forEach(System.err::println);
        return true;
    }

    @Override
    public String toString() {
        return HIGH_SCORE + "_Command";
    }
}
