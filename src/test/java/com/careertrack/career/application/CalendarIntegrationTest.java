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

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CalendarIntegrationTest {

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
    void setUp() {
        jdbc.update("delete from applications");
        alice = UUID.randomUUID();
        bob = UUID.randomUUID();
    }

    private ResultActions as(UUID user, MockHttpServletRequestBuilder request, String json) throws Exception {
        request.header("Authorization", "Bearer " + auth.accessToken(user));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    private String create(UUID user, String company, String status, String appliedAt) throws Exception {
        String applied = appliedAt == null ? "" : ",\"appliedAt\":\"" + appliedAt + "\"";
        String body = as(user, post("/api/career/applications"),
                "{\"companyName\":\"" + company + "\",\"positionTitle\":\"Backend\",\"status\":\"" + status + "\"" + applied + "}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private void step(UUID user, String app, String name, String state, Instant at) throws Exception {
        String when = at == null ? "" : ",\"scheduledAt\":\"" + at + "\"";
        as(user, post("/api/career/applications/" + app + "/steps"),
                "{\"name\":\"" + name + "\",\"state\":\"" + state + "\"" + when + "}")
                .andExpect(status().isCreated());
    }

    private void archive(UUID user, String app) throws Exception {
        as(user, post("/api/career/applications/" + app + "/archive"), "{\"version\":0,\"archived\":true}")
                .andExpect(status().isOk());
    }

    private static final String FROM = "2026-12-01T00:00:00Z";
    private static final String UNTIL = "2027-01-01T00:00:00Z";

    private MockHttpServletRequestBuilder range(String from, String until) {
        return get("/api/career/calendar").param("from", from).param("until", until);
    }

    @Test
    void listsEveryStateInOrderIncludingTheStartButNotTheEnd() throws Exception {
        String app = create(alice, "Bank B", "IN_PROCESS", null);
        step(alice, app, "Later", "PENDING", Instant.parse("2026-12-20T03:00:00Z"));
        step(alice, app, "First", "PASSED", Instant.parse(FROM));
        step(alice, app, "At end", "PENDING", Instant.parse(UNTIL));
        step(alice, app, "Before", "PENDING", Instant.parse("2026-11-30T23:59:59Z"));
        step(alice, app, "No date", "PENDING", null);

        as(alice, range(FROM, UNTIL), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].stepName").value(contains("First", "Later")))
                .andExpect(jsonPath("$.data.items[0].state").value("PASSED"))
                .andExpect(jsonPath("$.data.items[0].applicationId").value(app))
                .andExpect(jsonPath("$.data.items[0].companyName").value("Bank B"))
                .andExpect(jsonPath("$.data.truncated").value(false));
    }

    @Test
    void hidesArchivedApplicationsAndOtherUsers() throws Exception {
        Instant at = Instant.parse("2026-12-10T03:00:00Z");
        String old = create(alice, "Old", "APPLIED", null);
        step(alice, old, "Archived", "PENDING", at);
        archive(alice, old);
        step(bob, create(bob, "Bob", "APPLIED", null), "Private", "PENDING", at);

        as(alice, range(FROM, UNTIL), null).andExpect(jsonPath("$.data.items", hasSize(0)));
        mockMvc.perform(range(FROM, UNTIL)).andExpect(status().isUnauthorized());
    }

    @Test
    void saysWhenTheListWasCut() throws Exception {
        for (int i = 0; i < 501; i++) {
            jdbc.update("""
                    with a as (insert into applications
                        (id, owner_user_id, company_name, position_title, status, created_at, updated_at)
                        values (gen_random_uuid(), ?, 'C', 'P', 'APPLIED', now(), now()) returning id, owner_user_id)
                    insert into application_steps
                        (id, application_id, owner_user_id, name, position, state, scheduled_at, created_at, updated_at)
                    select gen_random_uuid(), id, owner_user_id, 'S', 0, 'PENDING', '2026-12-05T00:00:00Z', now(), now() from a
                    """, alice);
        }
        as(alice, range(FROM, UNTIL), null)
                .andExpect(jsonPath("$.data.items", hasSize(500)))
                .andExpect(jsonPath("$.data.truncated").value(true));
    }

    @Test
    void rejectsInvalidRanges() throws Exception {
        as(alice, range(FROM, "2027-01-15T00:00:00Z"), null).andExpect(status().isOk());
        as(alice, range(FROM, "2027-01-15T00:00:01Z"), null).andExpect(status().isBadRequest());
        as(alice, range(UNTIL, FROM), null).andExpect(status().isBadRequest());
        as(alice, range(FROM, FROM), null).andExpect(status().isBadRequest());
        as(alice, range("tomorrow", UNTIL), null).andExpect(status().isBadRequest());
        as(alice, range("+1000000000-12-01T00:00:00Z", "+1000000000-12-02T00:00:00Z"), null)
                .andExpect(status().isBadRequest());
        as(alice, get("/api/career/calendar"), null).andExpect(status().isBadRequest());
    }
}
