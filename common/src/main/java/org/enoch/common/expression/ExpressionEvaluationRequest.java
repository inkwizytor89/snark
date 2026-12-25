package org.enoch.common.expression;

import java.util.Map;

public record ExpressionEvaluationRequest(String expression, Map<String, Object> context, String returnType) {
}
