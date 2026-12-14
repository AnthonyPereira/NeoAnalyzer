package com.neosoft.neoanalyzer.inventory;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.neosoft.neoanalyzer.inventory.StackDetector.StackItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Obsolescence (E2-07) : interroge endoflife.date pour Java, Spring Boot, Angular et Node.js. */
@Component
public class EolChecker {

    private static final Logger log = LoggerFactory.getLogger(EolChecker.class);
    static final String BASE_URL = "https://endoflife.date/api/";

    /** Nom de la stack détectée -> produit endoflife.date. */
    static final Map<String, String> PRODUCTS = Map.of("Java", "eclipse-temurin", "Spring Boot", "spring-boot",
            "Angular", "angular", "Node.js", "nodejs");

    public record EolCheck(String product, String version, String eolDate, String status, String sourceUrl,
                           String checkedAt) {
    }

    private final RestClient http;
    private final JsonMapper mapper;

    @Autowired
    public EolChecker(RestClient.Builder builder, JsonMapper mapper) {
        this(builder.requestFactory(new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {{
            setReadTimeout(Duration.ofSeconds(10));
        }}), mapper, true);
    }

    /** Pour les tests : conserve la fabrique de requêtes du builder (MockRestServiceServer). */
    EolChecker(RestClient.Builder builder, JsonMapper mapper, boolean unused) {
        this.http = builder.build();
        this.mapper = mapper;
    }

    public List<EolCheck> check(List<StackItem> stack) {
        List<EolCheck> out = new ArrayList<>();
        Map<String, JsonNode> cache = new HashMap<>();
        for (StackItem item : stack) {
            String product = PRODUCTS.get(item.name());
            if (product == null || item.version() == null || !Set.of("FRAMEWORK", "RUNTIME").contains(item.kind())) {
                continue;
            }
            String url = BASE_URL + product + ".json";
            String now = Instant.now().toString();
            JsonNode cycles = cache.computeIfAbsent(url, this::fetch);
            out.add(evaluate(item.name(), item.version().startsWith("1.") ? item.version().substring(2) : item.version(), url, now, cycles));
        }
        return out;
    }

    private JsonNode fetch(String url) {
        try {
            String body = http.get().uri(url).header("Accept", "application/json").retrieve().body(String.class);
            JsonNode n = mapper.readTree(body);
            return n.isArray() ? n : null;
        } catch (Exception e) {
            log.warn("endoflife.date indisponible ({}) : {}", url, e.toString());
            return null;
        }
    }

    static EolCheck evaluate(String name, String version, String url, String now, JsonNode cycles) {
        if (cycles == null) {
            return new EolCheck(name, version, null, "UNKNOWN", url, now);
        }
        String[] parts = version.split("\\.");
        List<String> candidates = parts.length > 1 ? List.of(parts[0] + "." + parts[1], parts[0]) : List.of(parts[0]);
        for (String cand : candidates) {
            for (JsonNode c : cycles) {
                if (cand.equals(c.path("cycle").asString())) {
                    JsonNode eol = c.path("eol");
                    if (eol.isBoolean()) {
                        return new EolCheck(name, version, null, eol.booleanValue() ? "EOL" : "SUPPORTED", url, now);
                    }
                    if (eol.isString()) {
                        try {
                            LocalDate d = LocalDate.parse(eol.asString());
                            return new EolCheck(name, version, d.toString(),
                                    d.isAfter(LocalDate.now()) ? "SUPPORTED" : "EOL", url, now);
                        } catch (Exception e) {
                            return new EolCheck(name, version, null, "UNKNOWN", url, now);
                        }
                    }
                }
            }
        }
        return new EolCheck(name, version, null, "UNKNOWN", url, now);
    }
}
