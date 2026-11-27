package com.careertrack.career.application;

import com.careertrack.career.support.TestAuthServer;
import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ApplicationListIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("career_db")
            .withUsername("test")
            .withPassword("test");

    private static final TestAuthServer auth = TestAuthServer.get();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("careertrack.access-token.jwk-set-uri", auth::jwksUri);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID alice;
    private UUID bob;

    @BeforeEach
    void seed() {
        jdbc.update("delete from applications");
        alice = UUID.randomUUID();
        bob = UUID.randomUUID();
        Instant now = Instant.now();

        insert(alice, "Startup A", "IN_PROCESS", now.minusSeconds(60), null);
        insert(alice, "Bank B", "APPLIED", now, null);
        insert(alice, "Old Corp", "REJECTED", now.minusSeconds(3600), now.minusSeconds(1800));
        insert(bob, "Bob's Secret Co", "OFFER", now, null);
    }

    private void insert(UUID owner, String company, String status, Instant updated, Instant archived) {
        jdbc.update("""
                insert into applications (id, owner_user_id, company_name, position_title, status,
                                          archived_at, version, created_at, updated_at)
                values (?, ?, ?, 'Backend Engineer', ?, ?, 0, ?, ?)
                """,
                UUID.randomUUID(), owner, company, status,
                archived == null ? null : Timestamp.from(archived),
                Timestamp.from(updated), Timestamp.from(updated));
    }

    private org.springframework.test.web.servlet.ResultActions list(String token, String query)
            throws Exception {
        var request = get("/api/career/applications" + query);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(request);
    }

    // =================================================================
    // Happy path and data isolation
    // =================================================================

    @Test
    void listsOnlyTheCallersActiveApplicationsNewestFirst() throws Exception {
        list(auth.accessToken(alice), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("200"))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Bank B"))
                .andExpect(jsonPath("$.data.items[1].companyName").value("Startup A"))
                .andExpect(jsonPath("$.data.items[*].companyName", not(hasItem("Bob's Secret Co"))))
                .andExpect(jsonPath("$.data.items[0].ownerUserId").doesNotExist())
                .andExpect(jsonPath("$.data.totalItems").value(2));
    }

    @Test
    void archivedListIsSeparate() throws Exception {
        list(auth.accessToken(alice), "?archived=true")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Old Corp"))
                .andExpect(jsonPath("$.data.items[0].archived").value(true));
    }

    @Test
    void anotherUserSeesOnlyTheirOwn() throws Exception {
        list(auth.accessToken(bob), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Bob's Secret Co"));
    }

    @Test
    void aNewUserHasAnEmptyList() throws Exception {
        list(auth.accessToken(UUID.randomUUID()), "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)))
                .andExpect(jsonPath("$.data.totalItems").value(0));
    }

    @Test
    void paginates() throws Exception {
        list(auth.accessToken(alice), "?size=1&page=1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Startup A"))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(2));
    }

    @Test
    void rejectsInvalidPaging() throws Exception {
        list(auth.accessToken(alice), "?size=101").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("400"));
        list(auth.accessToken(alice), "?page=-1").andExpect(status().isBadRequest());
        list(auth.accessToken(alice), "?size=abc").andExpect(status().isBadRequest());
    }

    // =================================================================
    // Token verification (ADR 0001)
    // =================================================================

    @Test
    void healthIsPublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void missingTokenIs401() throws Exception {
        list(null, "").andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIs401() throws Exception {
        // Beyond the 30 s clock skew.
        list(auth.accessToken(alice, c -> c.expirationTime(Date.from(Instant.now().minusSeconds(120)))), "")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongIssuerIs401() throws Exception {
        list(auth.accessToken(alice, c -> c.issuer("someone-else")), "")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongAudienceIs401() throws Exception {
        list(auth.accessToken(alice, c -> c.audience("another-api")), "")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenIs401() throws Exception {
        list(auth.accessToken(alice, c -> c.claim("type", "REFRESH")), "")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void usernameSubjectIs401() throws Exception {
        // Legacy-style subject: never accepted outside Auth.
        list(auth.accessToken(alice, c -> c.subject("dhito")), "")
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenFromAnotherKeyWithOurKidIs401() throws Exception {
        JWTClaimsSet claims = TestAuthServer.accessClaims(alice).build();
        list(auth.signWithAttackerKeyUsingOurKid(claims), "").andExpect(status().isUnauthorized());
    }

    @Test
    void unknownKidIs401() throws Exception {
        JWTClaimsSet claims = TestAuthServer.accessClaims(alice).build();
        list(auth.signWithUnknownKid(claims), "").andExpect(status().isUnauthorized());
    }

    @Test
    void hmacTokenIs401() throws Exception {
        JWTClaimsSet claims = TestAuthServer.accessClaims(alice).build();
        byte[] secret = "a-32-byte-secret-for-hs256-tests!".getBytes(StandardCharsets.UTF_8);
        list(auth.hs256(claims, secret), "").andExpect(status().isUnauthorized());
    }

    @Test
    void unsignedTokenIs401() throws Exception {
        JWTClaimsSet claims = TestAuthServer.accessClaims(alice).build();
        list(auth.unsigned(claims), "").andExpect(status().isUnauthorized());
    }

    @Test
    void pathsOutsideTheApiAreDenied() throws Exception {
        mockMvc.perform(get("/api/other").header("Authorization", "Bearer " + auth.accessToken(alice)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }
}
