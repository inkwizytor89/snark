package org.enoch.snark.instance.si.module.building;

import org.enoch.common.type.Technology;

public class BuildRequest {

    public Technology technology;
    public Long level;

    public BuildRequest(Technology technology, long level) {
        this.technology = technology;
        this.level = level;
    }

    @Override
    public String toString() {
        return technology.name() + " " + level;
    }
}
