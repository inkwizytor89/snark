package org.enoch.conductor.instance;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

@Data
public class InstanceProfile {

    private String id;
    private String databaseName;
    private String properties;
    private String discordChannelId;
    @JsonProperty("auto-start")
    private String autoStart = "off";
}