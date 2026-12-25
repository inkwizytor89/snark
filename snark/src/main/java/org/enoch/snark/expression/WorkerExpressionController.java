package org.enoch.snark.expression;

import jakarta.servlet.http.HttpServletRequest;
import org.enoch.common.expression.ExpressionCacheResponse;
import org.enoch.common.expression.ExpressionEvaluationRequest;
import org.enoch.common.expression.ExpressionEvaluationResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/internal/expressions")
public class WorkerExpressionController {
    private final ExpressionCache cache;
    private final ExpressionService expressionService;
    private final String instanceId;

    public WorkerExpressionController(ExpressionCache cache, ExpressionService expressionService,
                                      @Value("${instanceId:${spring.application.name:snark}}") String instanceId) {
        this.cache = cache;
        this.expressionService = expressionService;
        this.instanceId = instanceId;
    }

    @GetMapping("/cache")
    public ExpressionCacheResponse cache(@RequestParam String instanceId, HttpServletRequest request) {
        WorkerExpressionRequestValidator.validate(this.instanceId, instanceId, request);
        return new ExpressionCacheResponse(this.instanceId, cache.snapshot());
    }

    @PostMapping("/evaluate")
    public ExpressionEvaluationResponse evaluate(@RequestParam String instanceId,
                                                  @RequestBody ExpressionEvaluationRequest evaluation,
                                                  HttpServletRequest request) {
        WorkerExpressionRequestValidator.validate(this.instanceId, instanceId, request);
        if (evaluation.expression() == null || evaluation.expression().isBlank()
                || evaluation.context() == null || evaluation.returnType() == null || evaluation.returnType().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expression, JSON context and return type are required");
        }
        try {
            Class<?> type = resolveType(evaluation.returnType().trim());
            Object result = expressionService.evaluate(evaluation.expression(), evaluation.context(), type);
            return new ExpressionEvaluationResponse(this.instanceId, String.valueOf(result));
        } catch (ClassNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown return type: " + evaluation.returnType(), e);
        } catch (IllegalArgumentException | IllegalStateException e) {
            String detail = e.getCause() == null ? e.getMessage() : e.getCause().getMessage();
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expression evaluation failed: " + detail, e);
        }
    }

    private Class<?> resolveType(String name) throws ClassNotFoundException {
        if (name.contains(".")) {
            return Class.forName(name, false, getClass().getClassLoader());
        }
        try {
            return Class.forName("java.lang." + name, false, getClass().getClassLoader());
        } catch (ClassNotFoundException e) {
            return Class.forName("java.util." + name, false, getClass().getClassLoader());
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("error", error.getReason()));
    }
}
