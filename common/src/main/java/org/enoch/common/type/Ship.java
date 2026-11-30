package org.enoch.common.type;

public enum Ship implements Technology {
    fighterLight(204L),
    fighterHeavy(205L),
    cruiser(206L),
    battleship(207L),
    interceptor(215L),
    bomber(211L),
    destroyer(213L),
    deathstar(214L),
    reaper(218L),
    explorer(219L),
    transporterSmall(202L),
    transporterLarge(203L),
    colonyShip(208L),
    recycler(209L),
    espionageProbe(210L),
    solarSatellite(212L);

    private final Long id;

    Ship(Long id) {
        this.id = id;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public UrlComponent getPage() {
        return UrlComponent.SHIPYARD;
    }
}
