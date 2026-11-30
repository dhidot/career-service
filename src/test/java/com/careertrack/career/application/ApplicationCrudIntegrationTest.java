package com.careertrack.career.application;

import com.careertrack.career.support.TestAuthServer;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ApplicationCrudIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("career_db").withUsername("test").withPassword("test");

    private static final TestAuthServer auth = TestAuthServer.get();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("careertrack.access-token.jwk-set-uri", auth::jwksUri);
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;

    private UUID alice;
    private UUID bob;

    @BeforeEach
    void users() {
        jdbc.update("delete from applications");
        alice = UUID.randomUUID();
        bob = UUID.randomUUID();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private ResultActions as(UUID user, MockHttpServletRequestBuilder request, String json) throws Exception {
        request.header("Authorization", "Bearer " + auth.accessToken(user));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    private String createFor(UUID user, String company) throws Exception {
        String body = as(user, post("/api/career/applications"),
                "{\"companyName\":\"" + company + "\",\"positionTitle\":\"Backend Engineer\",\"status\":\"APPLIED\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private int versionOf(UUID user, String id) throws Exception {
        String body = as(user, get("/api/career/applications/" + id), null)
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.version");
    }

    // ------------------------------------------------------------------
    // create / read
    // ------------------------------------------------------------------

    @Test
    void createsWithNormalisedFieldsAndACreatedEvent() throws Exception {
        String body = as(alice, post("/api/career/applications"), """
                {"companyName":"  Bank B  ","positionTitle":"Backend Engineer",
                 "jobUrl":"https://jobs.example.com/123","location":"  ",
                 "workMode":"HYBRID","appliedAt":"2026-11-20"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("201"))
                .andExpect(jsonPath("$.data.companyName").value("Bank B"))
                .andExpect(jsonPath("$.data.location").doesNotExist())
                .andExpect(jsonPath("$.data.status").value("WISHLIST"))
                .andExpect(jsonPath("$.data.workMode").value("HYBRID"))
                .andExpect(jsonPath("$.data.appliedAt").value("2026-11-20"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.archived").value(false))
                .andExpect(jsonPath("$.data.ownerUserId").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        String id = JsonPath.read(body, "$.data.id");
        as(alice, get("/api/career/applications/" + id + "/timeline"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].type").value("CREATED"))
                .andExpect(jsonPath("$.data[0].toStatus").value("WISHLIST"));
    }

    @Test
    void ownerIsAlwaysTakenFromTheToken() throws Exception {
        // An ownerUserId in the body is ignored (and rejected as unknown is not needed).
        String body = as(alice, post("/api/career/applications"),
                "{\"companyName\":\"A\",\"positionTitle\":\"B\",\"ownerUserId\":\"" + bob + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.data.id");

        UUID owner = jdbc.queryForObject("select owner_user_id from applications where id = ?::uuid", UUID.class, id);
        assertThat(owner).isEqualTo(alice);
    }

    // ------------------------------------------------------------------
    // ownership on every endpoint
    // ------------------------------------------------------------------

    @Test
    void anotherUsersApplicationIsNotFoundOnEveryEndpoint() throws Exception {
        String id = createFor(alice, "Alice Co");
        String path = "/api/career/applications/" + id;

        as(bob, get(path), null).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("404"));
        as(bob, put(path), "{\"version\":0,\"companyName\":\"X\",\"positionTitle\":\"Y\"}")
                .andExpect(status().isNotFound());
        as(bob, patch(path + "/status"), "{\"version\":0,\"status\":\"REJECTED\"}")
                .andExpect(status().isNotFound());
        as(bob, post(path + "/archive"), "{\"version\":0,\"archived\":true}")
                .andExpect(status().isNotFound());
        as(bob, get(path + "/timeline"), null).andExpect(status().isNotFound());

        // Nothing changed for Alice.
        as(alice, get(path), null)
                .andExpect(jsonPath("$.data.companyName").value("Alice Co"))
                .andExpect(jsonPath("$.data.status").value("APPLIED"))
                .andExpect(jsonPath("$.data.version").value(0));
    }

    @Test
    void unknownIdIs404AndMalformedIdIs400() throws Exception {
        as(alice, get("/api/career/applications/" + UUID.randomUUID()), null).andExpect(status().isNotFound());
        as(alice, get("/api/career/applications/not-a-uuid"), null).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------
    // update / status / archive with optimistic locking
    // ------------------------------------------------------------------

    @Test
    void updatesDetailsAndBumpsTheVersion() throws Exception {
        String id = createFor(alice, "Old Name");

        as(alice, put("/api/career/applications/" + id),
                "{\"version\":0,\"companyName\":\"New Name\",\"positionTitle\":\"Senior Backend\",\"workMode\":\"REMOTE\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.companyName").value("New Name"))
                .andExpect(jsonPath("$.data.workMode").value("REMOTE"))
                .andExpect(jsonPath("$.data.status").value("APPLIED"))
                .andExpect(jsonPath("$.data.version").value(1));

        as(alice, get("/api/career/applications/" + id + "/timeline"), null)
                .andExpect(jsonPath("$.data[0].type").value("UPDATED"));
    }

    @Test
    void staleVersionIs409AndChangesNothing() throws Exception {
        String id = createFor(alice, "Bank B");
        as(alice, put("/api/career/applications/" + id),
                "{\"version\":0,\"companyName\":\"Tab 1\",\"positionTitle\":\"X\"}")
                .andExpect(status().isOk());

        // Second tab still holds version 0.
        as(alice, put("/api/career/applications/" + id),
                "{\"version\":0,\"companyName\":\"Tab 2\",\"positionTitle\":\"X\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("409"));
        as(alice, patch("/api/career/applications/" + id + "/status"), "{\"version\":0,\"status\":\"OFFER\"}")
                .andExpect(status().isConflict());

        as(alice, get("/api/career/applications/" + id), null)
                .andExpect(jsonPath("$.data.companyName").value("Tab 1"))
                .andExpect(jsonPath("$.data.status").value("APPLIED"));
    }

    @Test
    void statusChangeIsRecordedWithFromAndTo() throws Exception {
        String id = createFor(alice, "Bank B");

        as(alice, patch("/api/career/applications/" + id + "/status"), "{\"version\":0,\"status\":\"IN_PROCESS\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROCESS"))
                .andExpect(jsonPath("$.data.version").value(1));

        as(alice, get("/api/career/applications/" + id + "/timeline"), null)
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[0].type").value("STATUS_CHANGED"))
                .andExpect(jsonPath("$.data[0].fromStatus").value("APPLIED"))
                .andExpect(jsonPath("$.data[0].toStatus").value("IN_PROCESS"))
                .andExpect(jsonPath("$.data[1].type").value("CREATED"));
    }

    @Test
    void anyStatusCanFollowAnyOther() throws Exception {
        // A personal tracker, not a rigid ATS.
        String id = createFor(alice, "Bank B");
        as(alice, patch("/api/career/applications/" + id + "/status"), "{\"version\":0,\"status\":\"ACCEPTED\"}")
                .andExpect(status().isOk());
        as(alice, patch("/api/career/applications/" + id + "/status"), "{\"version\":1,\"status\":\"WISHLIST\"}")
                .andExpect(status().isOk());
    }

    @Test
    void noOpChangesDoNotCreateEventsOrNewVersions() throws Exception {
        String id = createFor(alice, "Bank B");

        as(alice, patch("/api/career/applications/" + id + "/status"), "{\"version\":0,\"status\":\"APPLIED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(0));
        as(alice, put("/api/career/applications/" + id),
                "{\"version\":0,\"companyName\":\"Bank B\",\"positionTitle\":\"Backend Engineer\"}")
                .andExpect(jsonPath("$.data.version").value(0));

        as(alice, get("/api/career/applications/" + id + "/timeline"), null)
                .andExpect(jsonPath("$.data", hasSize(1)));
    }

    @Test
    void archiveMovesBetweenListsAndIsReversible() throws Exception {
        String id = createFor(alice, "Bank B");

        as(alice, post("/api/career/applications/" + id + "/archive"), "{\"version\":0,\"archived\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.archived").value(true))
                .andExpect(jsonPath("$.data.status").value("APPLIED"));

        as(alice, get("/api/career/applications"), null).andExpect(jsonPath("$.data.items", hasSize(0)));
        as(alice, get("/api/career/applications?archived=true"), null).andExpect(jsonPath("$.data.items", hasSize(1)));

        as(alice, post("/api/career/applications/" + id + "/archive"), "{\"version\":1,\"archived\":false}")
                .andExpect(jsonPath("$.data.archived").value(false));

        as(alice, get("/api/career/applications/" + id + "/timeline"), null)
                .andExpect(jsonPath("$.data[0].type").value("UNARCHIVED"))
                .andExpect(jsonPath("$.data[1].type").value("ARCHIVED"));
    }

    // ------------------------------------------------------------------
    // list filters
    // ------------------------------------------------------------------

    @Test
    void filtersByStatusAndSearchesCompanyOrPosition() throws Exception {
        createFor(alice, "Bank Mandiri");
        String startup = createFor(alice, "Startup 100%");
        createFor(bob, "Bank Bob");
        as(alice, patch("/api/career/applications/" + startup + "/status"), "{\"version\":0,\"status\":\"OFFER\"}")
                .andExpect(status().isOk());

        as(alice, get("/api/career/applications?status=OFFER"), null)
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Startup 100%"));
        as(alice, get("/api/career/applications?q=bank"), null)
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Bank Mandiri"));
        as(alice, get("/api/career/applications?q=backend"), null)
                .andExpect(jsonPath("$.data.items", hasSize(2)));
        // % is a literal character, not a wildcard.
        // MockMvc re-encodes URL templates, so pass q as a real parameter.
        as(alice, get("/api/career/applications").param("q", "100%"), null)
                .andExpect(jsonPath("$.data.items", hasSize(1)));
        as(alice, get("/api/career/applications").param("q", "%"), null)
                .andExpect(jsonPath("$.data.items", hasSize(1)));
        as(alice, get("/api/career/applications").param("q", "_"), null)
                .andExpect(jsonPath("$.data.items", hasSize(0)));
        as(alice, get("/api/career/applications?status=NOPE"), null).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------
    // validation
    // ------------------------------------------------------------------

    @Test
    void rejectsInvalidInput() throws Exception {
        String create = "/api/career/applications";

        as(alice, post(create), "{\"companyName\":\"  \",\"positionTitle\":\"X\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.companyName").exists());
        as(alice, post(create), "{\"companyName\":\"" + "x".repeat(151) + "\",\"positionTitle\":\"X\"}")
                .andExpect(status().isBadRequest());
        as(alice, post(create), "{\"companyName\":\"A\",\"positionTitle\":\"X\",\"jobUrl\":\"javascript:alert(1)\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.jobUrl").exists());
        as(alice, post(create), "{\"companyName\":\"A\",\"positionTitle\":\"X\",\"workMode\":\"MARS\"}")
                .andExpect(status().isBadRequest());
        as(alice, post(create), "{not json").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed request body"));

        String future = LocalDate.now(ZoneOffset.UTC).plusDays(5).toString();
        as(alice, post(create), "{\"companyName\":\"A\",\"positionTitle\":\"X\",\"appliedAt\":\"" + future + "\"}")
                .andExpect(status().isBadRequest());

        String id = createFor(alice, "Bank B");
        as(alice, put(create + "/" + id), "{\"companyName\":\"A\",\"positionTitle\":\"X\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.version").exists());
        as(alice, patch(create + "/" + id + "/status"), "{\"version\":0}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void requiresAToken() throws Exception {
        mockMvc.perform(post("/api/career/applications").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\":\"A\",\"positionTitle\":\"X\"}"))
                .andExpect(status().isUnauthorized());
    }
}
