package com.careertrack.career.common;

import com.careertrack.career.support.TestAuthServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs on a real port: with MockMvc there is no forward to /error, which is
 * where unknown paths used to turn into 403.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class UnknownPathIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("career_db").withUsername("test").withPassword("test");

    private static final TestAuthServer auth = TestAuthServer.get();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("careertrack.access-token.jwk-set-uri", auth::jwksUri);
    }

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final String token = auth.accessToken(UUID.randomUUID());

    private HttpResponse<String> send(String method, String path, boolean signedIn) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (signedIn) {
            request.header("Authorization", "Bearer " + token);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void unknownCareerPathIs404() throws Exception {
        HttpResponse<String> response = send("GET", "/api/career/does-not-exist", true);
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("\"code\":\"404\"");
    }

    @Test
    void wrongMethodIs405() throws Exception {
        HttpResponse<String> response = send("DELETE", "/api/career/cv/draft", true);
        assertThat(response.statusCode()).isEqualTo(405);
        assertThat(response.body()).contains("\"code\":\"405\"");
    }

    @Test
    void unknownPathWithoutATokenIsStill401() throws Exception {
        assertThat(send("GET", "/api/career/does-not-exist", false).statusCode()).isEqualTo(401);
    }

    @Test
    void pathsOutsideTheCareerApiStayDenied() throws Exception {
        assertThat(send("GET", "/admin", true).statusCode()).isEqualTo(403);
    }
}
