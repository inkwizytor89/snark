package org.enoch.snark.expression;

import jakarta.servlet.http.HttpServletRequest;
import org.enoch.common.expression.CacheEntriesResponse;
import org.enoch.common.expression.CacheEntryPutRequest;
import org.enoch.common.expression.CacheEntryPutResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/internal/expressions/cache-entries")
public class WorkerCacheEntryController {
    private final CacheEntryService entries;
    private final ExpressionCache expressionCache;
    private final String instanceId;

    public WorkerCacheEntryController(CacheEntryService entries, ExpressionCache expressionCache,
                                      @Value("${instanceId:${spring.application.name:snark}}") String instanceId) {
        this.entries = entries;
        this.expressionCache = expressionCache;
        this.instanceId = instanceId;
    }

    @GetMapping
    public CacheEntriesResponse list(@RequestParam String instanceId, HttpServletRequest request) {
        WorkerExpressionRequestValidator.validate(this.instanceId, instanceId, request);
        return new CacheEntriesResponse(this.instanceId, entries.list());
    }

    @PutMapping
    public CacheEntryPutResponse put(@RequestParam String instanceId, @RequestBody CacheEntryPutRequest entry,
                                     HttpServletRequest request) {
        WorkerExpressionRequestValidator.validate(this.instanceId, instanceId, request);
        if (entry.key() == null || entry.key().isBlank() || entry.value() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Key and value are required");
        }
        entries.put(entry.key(), entry.value());
        expressionCache.clearAll();
        return new CacheEntryPutResponse(this.instanceId, true);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("error", error.getReason()));
    }
}
