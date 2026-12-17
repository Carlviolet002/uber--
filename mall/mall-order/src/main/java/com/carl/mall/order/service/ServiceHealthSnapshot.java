package com.carl.mall.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ServiceHealthSnapshot {
    private final ObjectMapper json;
    private final Environment environment;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(700)).build();

    public Map<String,String> read(Map<String, Map<String,Long>> samples) {
        var jobs = new LinkedHashMap<String,CompletableFuture<String>>();
        int port = 8080;
        for (String name : List.of("gateway","user","shop","order","dispatch","chat")) {
            String url = environment.getProperty("MALL_SERVICES_"+name.toUpperCase(Locale.ROOT)+"_URL",
                    "http://localhost:" + port++);
            try {
                var req = HttpRequest.newBuilder(URI.create(url + "/actuator/health"))
                        .timeout(Duration.ofMillis(1500)).GET().build();
                jobs.put(name,http.sendAsync(req,HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
                    try {
                        var root = json.readTree(response.body());
                        var details = root.path("components").path("runtimeSnapshot").path("details");
                        if (details.isObject()) {
                            var values = new LinkedHashMap<String,Long>();
                            for (String field : List.of("heapMiB","threads","gcCount","connections"))
                                if (details.path(field).isNumber()) values.put(field,details.get(field).asLong());
                            samples.put(name,values);
                        }
                        return root.path("status").asText("UNKNOWN");
                    }
                    catch (Exception e) { return "HTTP " + response.statusCode(); }
                }).exceptionally(error -> "UNREACHABLE"));
            } catch (IllegalArgumentException e) {
                jobs.put(name, CompletableFuture.completedFuture("INVALID_URL"));
            }
        }
        Map<String,String> status = new LinkedHashMap<>();
        jobs.forEach((key, job) -> status.put(key,job.join()));
        return status;
    }
}
