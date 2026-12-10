package org.enoch.snark.expression.function.sql;

import lombok.RequiredArgsConstructor;
import org.enoch.snark.db.repository.QueryService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class SqlFunctions {

    private final QueryService queryService;

    public List<String> evaluateSql(String query) {
        return queryService.runString(query);
    }
}
