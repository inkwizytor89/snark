package org.enoch.snark.expression;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetAddress;
import java.net.UnknownHostException;

final class WorkerExpressionRequestValidator {
    private WorkerExpressionRequestValidator() {
    }

    static void validate(String instanceId, String requestedId, HttpServletRequest request) {
        try {
            if (!InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress()
                    || request.getHeader("Origin") != null) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only local conductor requests are allowed");
            }
        } catch (UnknownHostException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid remote address", e);
        }
        if (!instanceId.equals(requestedId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Instance ID mismatch");
        }
    }
}
