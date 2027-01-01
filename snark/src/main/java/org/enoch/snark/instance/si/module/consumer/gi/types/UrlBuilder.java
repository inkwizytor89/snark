package org.enoch.snark.instance.si.module.consumer.gi.types;

import org.enoch.common.type.UrlComponent;

import java.util.HashMap;

public class UrlBuilder {

    static final String PAGE_TERM = "page=";
    static final String COMPONENT_TERM = "component=";

    static final String CP_PARAM = "cp";
    static final String GALAXY_PARAM = "galaxy";
    static final String SYSTEM_PARAM = "system";
    static final String POSITION_PARAM = "position";
    static final String TYPE_PARAM = "type";
    static final String MISSION_PARAM = "mission";
    static final String SITE_PARAM = "site";
    static final String TAB_PARAM = "tab";

    private final String baseUrl;
    private final UrlPage page;
    private UrlComponent component;
    private final HashMap<String,Object> params = new HashMap<>();

    UrlBuilder(String baseUrl, UrlPage page) {
        this.baseUrl = baseUrl;
        this.page = page;
    }

    UrlBuilder(String baseUrl, UrlComponent component) {
        this.baseUrl = baseUrl;
        this.page = UrlPage.INGAME;
        this.component = component;
    }

    UrlBuilder param(String name, Object value) {
        params.put(name, value);
        return this;
    }

    String get() {
        StringBuilder builder = new StringBuilder(baseUrl).append("?");

        if (page == null) throw new RuntimeException("Missing term to build url");
        builder.append(PAGE_TERM).append(page.name().toLowerCase());

        if (component != null) builder.append("&").append(COMPONENT_TERM).append(component.name().toLowerCase());

        params.forEach((name, value) -> {
            if (value != null) builder.append("&").append(name).append("=").append(value);
        });

        return builder.toString();
    }

}
