package com.footballverse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import static org.junit.jupiter.api.Assertions.*;

class FootballVerseApplicationTests {
    @Test
    void startsOverHttpAndReportsRealDatasetAvailability() throws Exception {
        try (var context = new SpringApplicationBuilder(FootballVerseApplication.class)
                .profiles("memory").run("--server.port=0");
             var client = HttpClient.newHttpClient()) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();
            var response = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/rooms/options"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, response.statusCode());
            var health = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/healthz"))
                    .GET().build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(200, health.statusCode());
            var privateRoom = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/room/TEST2345"))
                    .GET().build(), HttpResponse.BodyHandlers.discarding());
            assertEquals("noindex, nofollow", privateRoom.headers().firstValue("X-Robots-Tag").orElseThrow());
            var options = tools.jackson.databind.json.JsonMapper.builder().build().readTree(response.body());
            assertTrue(options.path("availability").path("WORLD_CUP").path("2").asBoolean());
            assertTrue(options.path("availability").path("UCL").path("2").asBoolean());
        }
    }
}
