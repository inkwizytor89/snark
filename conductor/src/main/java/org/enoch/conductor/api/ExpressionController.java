package org.enoch.conductor.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.enoch.common.expression.ExpressionCacheResponse;
import org.enoch.common.expression.ExpressionEvaluationRequest;
import org.enoch.common.expression.ExpressionEvaluationResponse;
import org.enoch.common.expression.CacheEntriesResponse;
import org.enoch.common.expression.CacheEntryPutRequest;
import org.enoch.common.expression.CacheEntryPutResponse;
import org.enoch.conductor.instance.ProfileRepository;
import org.enoch.conductor.process.WorkerRestPortResolver;
import org.enoch.conductor.ws.WorkerSocketHandler;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/instances/{id}/expressions")
public class ExpressionController {
    private final ProfileRepository profiles;
    private final WorkerSocketHandler sockets;
    private final ObjectMapper objectMapper;
    private final HttpClient client = HttpClient.newHttpClient();

    public ExpressionController(ProfileRepository profiles, WorkerSocketHandler sockets, ObjectMapper objectMapper) {
        this.profiles = profiles;
        this.sockets = sockets;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/cache")
    public ExpressionCacheResponse cache(@PathVariable String id, HttpServletRequest request) throws Exception {
        validateRequest(id, request);
        ExpressionCacheResponse response = send(id, "cache", null, ExpressionCacheResponse.class);
        if (!id.equals(response.instanceId()) || response.entries() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid worker cache response");
        }
        return response;
    }

    @PostMapping("/evaluate")
    public ExpressionEvaluationResponse evaluate(@PathVariable String id,
                                                   @RequestBody ExpressionEvaluationRequest evaluation,
                                                   HttpServletRequest request) throws Exception {
        validateRequest(id, request);
        ExpressionEvaluationResponse response = send(id, "evaluate", evaluation, ExpressionEvaluationResponse.class);
        if (!id.equals(response.instanceId()) || response.result() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid worker evaluation response");
        }
        return response;
    }

    @GetMapping("/cache-entries")
    public CacheEntriesResponse cacheEntries(@PathVariable String id, HttpServletRequest request) throws Exception {
        validateRequest(id, request);
        CacheEntriesResponse response = send(id, "cache-entries", null, CacheEntriesResponse.class);
        if (response == null || !id.equals(response.instanceId()) || response.entries() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid worker cache entries response");
        }
        return response;
    }

    @PutMapping("/cache-entries")
    public CacheEntryPutResponse putCacheEntry(@PathVariable String id, @RequestBody CacheEntryPutRequest entry,
                                               HttpServletRequest request) throws Exception {
        validateRequest(id, request);
        CacheEntryPutResponse response = send(id, "cache-entries", entry, CacheEntryPutResponse.class);
        if (response == null || !id.equals(response.instanceId()) || response.success() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Invalid worker cache entry response");
        }
        return response;
    }

    private void validateRequest(String id, HttpServletRequest request) throws Exception {
        try {
            String host = request.getServerName();
            if (!InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress()
                    || !(host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1")
                    || host.equals("::1") || host.equals("[::1]"))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Expressions are available only on localhost");
            }
            String origin = request.getHeader("Origin");
            if (origin != null) {
                URI uri = URI.create(origin);
                int port = uri.getPort() == -1 ? ("https".equals(uri.getScheme()) ? 443 : 80) : uri.getPort();
                if (!request.getScheme().equalsIgnoreCase(uri.getScheme())
                        || !host.equalsIgnoreCase(uri.getHost()) || request.getServerPort() != port) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cross-origin expression requests are not allowed");
                }
            }
            String fetchSite = request.getHeader("Sec-Fetch-Site");
            if (fetchSite != null && !fetchSite.equals("same-origin") && !fetchSite.equals("none")) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cross-origin expression requests are not allowed");
            }
        } catch (IllegalArgumentException | UnknownHostException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid request origin or address", e);
        }
        if (profiles.findById(id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Instance not found");
        }
        if (sockets.getRegisteredSessionId(id) == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Instance is offline");
        }
    }

    private <T> T send(String id, String path, Object body, Class<T> responseType) {
        URI uri = URI.create("http://127.0.0.1:" + WorkerRestPortResolver.resolve(id)
                + "/api/internal/expressions/" + path + "?instanceId=" + URLEncoder.encode(id, StandardCharsets.UTF_8));
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
            if (body == null) {
                builder.GET();
            } else {
                builder.header("Content-Type", "application/json");
                HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body));
                if (body instanceof CacheEntryPutRequest) {
                    builder.PUT(publisher);
                } else {
                    builder.POST(publisher);
                }
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                JsonNode payload = objectMapper.readTree(response.body());
                String message = payload != null && payload.hasNonNull("error")
                        ? payload.get("error").asText() : "Worker returned HTTP " + response.statusCode();
                HttpStatus status = response.statusCode() == 400 ? HttpStatus.BAD_REQUEST : HttpStatus.BAD_GATEWAY;
                throw new ResponseStatusException(status, message);
            }
            return objectMapper.readValue(response.body(), responseType);
        } catch (HttpTimeoutException e) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Worker expression request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Worker expression request interrupted", e);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Worker expression request failed: " + e.getMessage(), e);
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> handleError(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("error", error.getReason()));
    }
}
