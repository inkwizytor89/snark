package org.enoch.common.config;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ThreadDefinition {
    public static final String MAIN = "main";

    @JsonAlias("thread")
    private String name;
    private String module;
    private String type;
    private String description;
    @JsonIgnore
    private LocalDateTime createdOn;
    @JsonIgnore
    private LocalDateTime updated;
    private List<ConfigDefinition> configs = new ArrayList<>();

    public ThreadDefinition(String name, String type, String description, List<ConfigDefinition> configs) {
        this.name = name;
        this.type = type;
        this.description = description;
        this.configs = configs == null ? new ArrayList<>() : configs;
    }
}
