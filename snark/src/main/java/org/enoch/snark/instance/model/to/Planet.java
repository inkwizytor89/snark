package org.enoch.snark.instance.model.to;

import com.fasterxml.jackson.annotation.JsonCreator;
import lombok.EqualsAndHashCode;
import org.apache.commons.lang3.StringUtils;
import org.enoch.snark.instance.model.Coordinate;
import org.enoch.snark.instance.model.types.ColonyType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.enoch.snark.instance.model.types.ColonyType.MOON;
import static org.enoch.snark.instance.model.types.ColonyType.PLANET;

@EqualsAndHashCode
public class Planet implements Coordinate {

    private static final Pattern FILE_COORDINATE = Pattern.compile("([pmd])_(\\d+)_(\\d+)_(\\d+)");
    public static final Integer GALAXY_INDEX = 1;
    public static final Integer SYSTEM_INDEX = 2;
    public static final Integer POSITION_INDEX = 3;

    public static final String SOURCE_STRING = "source";
    public static final String TARGET_STRING = "target";
    public static Planet SOURCE_TERM = parse("p[-1.-1,-1]");
    public static Planet TARGET_TERM = parse("p[-2.-2,-2]");

    public ColonyType type = PLANET;
    public Integer galaxy;
    public Integer system;
    public Integer position;

    protected Planet() {
    }

    public Planet(String input) {
        this(input, 'm' == input.charAt(0) ? ColonyType.MOON : PLANET);
    }

    public Planet(String input, ColonyType type) {
        this.type = type;
        loadPlanetCoordinate(input);
    }

    public Planet(Integer galaxy, Integer system, Integer position) {
        this(galaxy, system, position, PLANET);
    }

    public Planet(Integer galaxy, Integer system, Integer position, ColonyType type) {
        this.galaxy = galaxy;
        this.system = system;
        this.position = position;
        this.type = type;
    }

    @JsonCreator
    public static Planet parse(String input) {
        if(StringUtils.isBlank(input)) return null;
        else if(SOURCE_STRING.equalsIgnoreCase(input.trim())) return SOURCE_TERM;
        else if(TARGET_STRING.equalsIgnoreCase(input.trim())) return TARGET_TERM;
        return new Planet(input);
    }

    public static Planet fromUnderscoreString(String input) {
        Matcher matcher = FILE_COORDINATE.matcher(input == null ? "" : input);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Invalid coordinate: " + input);
        }
        ColonyType type = switch (matcher.group(1)) {
            case "m" -> MOON;
            case "d" -> ColonyType.DEBRIS;
            default -> PLANET;
        };
        try {
            return new Planet(Integer.valueOf(matcher.group(2)), Integer.valueOf(matcher.group(3)),
                    Integer.valueOf(matcher.group(4)), type);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Invalid coordinate: " + input, exception);
        }
    }

    public static List<Planet> fromString(String code) {
        List<Planet> colonies = new ArrayList<>();
        String[] planetStrings = code.split(";");
        for(String string : planetStrings) {
            colonies.add(new Planet(string));
        }
        return colonies;
    }

    public Planet swapType() {
        type = PLANET.equals(type) ? MOON : PLANET;
        return this;
    }

    public Planet toSpace() {
        type = PLANET;
        position = 16;
        return this;
    }

    public Long calculateDistance(Planet planet, int galaxyMax) {
        if(!galaxy.equals(planet.galaxy)) {
            return roundDistance(galaxy, planet.galaxy, galaxyMax) *20000;
        } else if(!system.equals(planet.system)) {
            return roundDistance(system, planet.system, 499) *95 +2700;
        } else if(!position.equals(planet.position)) {
            return roundDistance(position, planet.position, 15)*5+1000;
        } else if(!type.equals(planet.type)) {
            return 5L;
        } else return 0L;
    }

    private Long roundDistance(Integer x1, Integer x2, Integer max) {
        return (long) Math.min(Math.abs(x1 - x2), max - Math.abs(x1 - x2));
    }

    public int distance(Planet planet) {
        return Math.abs(planet.galaxy - galaxy) * 1000 + Math.abs(planet.system - system)*10 + Math.abs(planet.position - position);
    }

    protected void loadPlanetCoordinate(String coordinateString) {
        try {
            String[] numbersTable = coordinateString.split("\\D+");
            galaxy = Integer.parseInt(numbersTable[GALAXY_INDEX]);
            system = Integer.parseInt(numbersTable[SYSTEM_INDEX]);
            position = Integer.parseInt(numbersTable[POSITION_INDEX]);
        } catch (ArrayIndexOutOfBoundsException e) {
            throw new IllegalStateException("Can not parse "+coordinateString+" to planet");
        }
    }

//    @Override
//    public boolean equals(Object obj) {
//        if(!(obj instanceof Planet)) return false;
//
//        Planet anotherPlanet = (Planet) obj;
//        return this.galaxy.equals(anotherPlanet.galaxy) &&
//                this.system.equals(anotherPlanet.system) &&
//                this.position.equals(anotherPlanet.position) &&
//                this.type.equals(anotherPlanet.type);
//    }

    public static String getCordinate(Planet planet) {
        return getCordinate(planet.galaxy, planet.system, planet.position);
    }

    public static String getCordinate(Integer galaxy, Integer system, Integer position) {
        return "["+galaxy+":"+system+":"+position+"]";
    }

    @Override
    public Planet toCoordinate() {
        return this;
    }

    public SystemView getSystemView() {
        return new SystemView(galaxy, system);
    }

    @Override
    public String toString() {
        // The leading type letter identifies whether this coordinate is a planet, moon, or debris field.
        return type.code()+getCordinate(galaxy, system, position);
    }
    public String toFileName() {
        return toString().replace(":","_");
    }

    public boolean is(ColonyType type) {
        return type.equals(this.type);
    }
}
