package org.eclipse.slm.selfdescriptionservice.app.aas;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntPredicate;

/**
 * A Keycloak token endpoint ({@code /token}), AAS registry ({@code /registry}), submodel registry
 * ({@code /submodel-registry}) and AAS ({@code /aas}) in one JDK HTTP server. Records every request.
 */
public class FakeBasyx implements AutoCloseable {

    public record Request(String method, String path, String authorization, String body) {
    }

    private final HttpServer server;
    private final String aasId;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger tokenCount = new AtomicInteger();
    private final AtomicInteger shellDescriptorCount = new AtomicInteger();
    private volatile int tokenStatus = 200;
    private volatile long tokenExpiresIn = 300;
    /** Gets the number (1, 2, ...) of the shell descriptor request; false lets it fail with 503. */
    private volatile IntPredicate shellDescriptorAvailable = n -> true;

    public FakeBasyx(String aasId) throws IOException {
        this.aasId = aasId;
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.createContext("/", this::handle);
        this.server.start();
    }

    public String url(String path) {
        return "http://127.0.0.1:" + this.server.getAddress().getPort() + path;
    }

    public List<Request> requests() {
        return List.copyOf(this.requests);
    }

    public List<Request> requestsTo(String pathPrefix) {
        return this.requests.stream().filter(r -> r.path().startsWith(pathPrefix)).toList();
    }

    public void tokenStatus(int status) {
        this.tokenStatus = status;
    }

    public void tokenExpiresIn(long seconds) {
        this.tokenExpiresIn = seconds;
    }

    public void shellDescriptorAvailable(IntPredicate available) {
        this.shellDescriptorAvailable = available;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var method = exchange.getRequestMethod();
            var path = exchange.getRequestURI().getPath();
            this.requests.add(new Request(method, path, exchange.getRequestHeaders().getFirst("Authorization"), body));

            if (path.equals("/token")) {
                if (this.tokenStatus != 200) {
                    respond(exchange, this.tokenStatus, "{\"error\":\"invalid_client\"}");
                } else {
                    respond(exchange, 200, "{\"access_token\":\"token-" + this.tokenCount.incrementAndGet()
                            + "\",\"token_type\":\"Bearer\",\"expires_in\":" + this.tokenExpiresIn + "}");
                }
            } else if (path.startsWith("/registry/shell-descriptors/") && method.equals("GET")) {
                if (this.shellDescriptorAvailable.test(this.shellDescriptorCount.incrementAndGet())) {
                    respond(exchange, 200, "{\"id\":\"" + this.aasId + "\",\"endpoints\":[{\"interface\":\"AAS-3.0\","
                            + "\"protocolInformation\":{\"href\":\"" + url("/aas") + "\"}}]}");
                } else {
                    respond(exchange, 503, "");
                }
            } else if (path.equals("/submodel-registry/submodel-descriptors") && method.equals("POST")) {
                respond(exchange, 201, body);
            } else if (path.equals("/aas") && method.equals("GET")) {
                respond(exchange, 200, "{\"modelType\":\"AssetAdministrationShell\",\"id\":\"" + this.aasId
                        + "\",\"assetInformation\":{\"assetKind\":\"Instance\"}}");
            } else if (path.equals("/aas/submodel-refs") && method.equals("POST")) {
                respond(exchange, 201, body);
            } else {
                respond(exchange, 404, "");
            }
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
    }

    @Override
    public void close() {
        this.server.stop(0);
    }
}
