package org.enoch.snark.instance.model.technology;

import org.enoch.common.type.Technology;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.enoch.common.type.UrlComponent;

@Getter
@AllArgsConstructor
public enum LFResearch implements Technology {

    ;

    private final Long id;

    @Override
    public UrlComponent getPage() {
        return null;
    }
}
