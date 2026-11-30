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

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ApplicationStepIntegrationTest {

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
    private String app;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("delete from applications");
        alice = UUID.randomUUID();
        bob = UUID.randomUUID();
        app = create(alice);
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

    private String create(UUID user) throws Exception {
        String body = as(user, post("/api/career/applications"),
                "{\"companyName\":\"Bank B\",\"positionTitle\":\"Backend\",\"status\":\"APPLIED\"}")
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String steps() {
        return "/api/career/applications/" + app + "/steps";
    }

    private String addStep(String name) throws Exception {
        String body = as(alice, post(steps()), "{\"name\":\"" + name + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private List<String> names() throws Exception {
        String body = as(alice, get(steps()), null).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data[*].name");
    }

    // ------------------------------------------------------------------
    // add / list
    // ------------------------------------------------------------------

    @Test
    void addsStepsInOrderWithDefaultsAndTimeline() throws Exception {
        as(alice, post(steps()), """
                {"name":"  Psychotest ","scheduledAt":"2026-12-03T02:00:00Z",
                 "location":"  https://meet.example.com/x ","note":"  "}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Psychotest"))
                .andExpect(jsonPath("$.data.state").value("PENDING"))
                .andExpect(jsonPath("$.data.position").value(0))
                .andExpect(jsonPath("$.data.scheduledAt").value("2026-12-03T02:00:00Z"))
                .andExpect(jsonPath("$.data.location").value("https://meet.example.com/x"))
                .andExpect(jsonPath("$.data.note").doesNotExist())
                .andExpect(jsonPath("$.data.version").value(0));
        addStep("HR interview");

        assertThat(names()).containsExactly("Psychotest", "HR interview");
        as(alice, get("/api/career/applications/" + app + "/timeline"), null)
                .andExpect(jsonPath("$.data[0].type").value("STEP_ADDED"))
                .andExpect(jsonPath("$.data[0].stepName").value("HR interview"))
                .andExpect(jsonPath("$.data[0].toStepState").value("PENDING"));
    }

    @Test
    void eachApplicationHasItsOwnSteps() throws Exception {
        addStep("Psychotest");
        String other = create(alice);
        as(alice, post("/api/career/applications/" + other + "/steps"), "{\"name\":\"Coding test\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.position").value(0));

        assertThat(names()).containsExactly("Psychotest");
    }

    @Test
    void stepChangesDoNotChangeTheMainStatusOrItsVersion() throws Exception {
        String step = addStep("Psychotest");
        Timestamp before = jdbc.queryForObject("select updated_at from applications where id = ?::uuid",
                Timestamp.class, app);

        as(alice, put(steps() + "/" + step), "{\"version\":0,\"name\":\"Psychotest\",\"state\":\"FAILED\"}")
                .andExpect(status().isOk());

        as(alice, get("/api/career/applications/" + app), null)
                .andExpect(jsonPath("$.data.status").value("APPLIED"))
                .andExpect(jsonPath("$.data.version").value(0));
        // ...but the application counts as recently active.
        Timestamp after = jdbc.queryForObject("select updated_at from applications where id = ?::uuid",
                Timestamp.class, app);
        assertThat(after).isAfterOrEqualTo(before);
        // The detail page can still change the status with the version it holds.
        as(alice, patch("/api/career/applications/" + app + "/status"), "{\"version\":0,\"status\":\"REJECTED\"}")
                .andExpect(status().isOk());
    }

    @Test
    void limitsStepsPerApplication() throws Exception {
        for (int i = 0; i < ApplicationStepService.MAX_STEPS; i++) {
            addStep("Step " + i);
        }
        as(alice, post(steps()), "{\"name\":\"One too many\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("An application can have at most 30 steps"));
    }

    @Test
    void concurrentAddsGetDistinctPositions() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                String name = "Parallel " + i;
                tasks.add(() -> as(alice, post(steps()), "{\"name\":\"" + name + "\"}")
                        .andReturn().getResponse().getStatus());
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : pool.invokeAll(tasks)) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsOnly(201);
        } finally {
            pool.shutdown();
        }

        List<Integer> positions = jdbc.queryForList(
                "select position from application_steps where application_id = ?::uuid order by position",
                Integer.class, app);
        assertThat(positions).containsExactly(0, 1, 2, 3, 4, 5);
    }

    // ------------------------------------------------------------------
    // update / remove
    // ------------------------------------------------------------------

    @Test
    void updateRecordsStateChangeAndDetailsSeparately() throws Exception {
        String step = addStep("Psychotest");

        as(alice, put(steps() + "/" + step),
                "{\"version\":0,\"name\":\"Psychotest online\",\"state\":\"PASSED\",\"note\":\"Score 85\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("PASSED"))
                .andExpect(jsonPath("$.data.note").value("Score 85"))
                .andExpect(jsonPath("$.data.version").value(1));

        String timeline = as(alice, get("/api/career/applications/" + app + "/timeline"), null)
                .andReturn().getResponse().getContentAsString();
        List<String> types = JsonPath.read(timeline, "$.data[*].type");
        assertThat(types).contains("STEP_STATE_CHANGED", "STEP_UPDATED");
        assertThat((List<String>) JsonPath.read(timeline, "$.data[?(@.type=='STEP_STATE_CHANGED')].fromStepState"))
                .containsExactly("PENDING");
        assertThat((List<String>) JsonPath.read(timeline, "$.data[?(@.type=='STEP_STATE_CHANGED')].toStepState"))
                .containsExactly("PASSED");
    }

    @Test
    void noOpUpdateCreatesNoEventAndKeepsVersion() throws Exception {
        String step = addStep("Psychotest");

        as(alice, put(steps() + "/" + step), "{\"version\":0,\"name\":\"Psychotest\",\"state\":\"PENDING\"}")
                .andExpect(jsonPath("$.data.version").value(0));

        as(alice, get("/api/career/applications/" + app + "/timeline"), null)
                .andExpect(jsonPath("$.data", hasSize(2)));
    }

    @Test
    void staleStepVersionIs409() throws Exception {
        String step = addStep("Psychotest");
        as(alice, put(steps() + "/" + step), "{\"version\":0,\"name\":\"A\",\"state\":\"PASSED\"}")
                .andExpect(status().isOk());

        as(alice, put(steps() + "/" + step), "{\"version\":0,\"name\":\"B\",\"state\":\"FAILED\"}")
                .andExpect(status().isConflict());
        as(alice, delete(steps() + "/" + step).param("version", "0"), null)
                .andExpect(status().isConflict());

        assertThat(names()).containsExactly("A");
    }

    @Test
    void removeKeepsHistoryReadable() throws Exception {
        String step = addStep("Psychotest");
        addStep("HR interview");

        as(alice, delete(steps() + "/" + step).param("version", "0"), null)
                .andExpect(status().isOk());

        assertThat(names()).containsExactly("HR interview");
        as(alice, get("/api/career/applications/" + app + "/timeline"), null)
                .andExpect(jsonPath("$.data[0].type").value("STEP_REMOVED"))
                .andExpect(jsonPath("$.data[0].stepName").value("Psychotest"));
        // New steps go after the remaining ones.
        as(alice, post(steps()), "{\"name\":\"Offer call\"}").andExpect(jsonPath("$.data.position").value(2));
    }

    // ------------------------------------------------------------------
    // reorder
    // ------------------------------------------------------------------

    @Test
    void reordersAllSteps() throws Exception {
        String a = addStep("A");
        String b = addStep("B");
        String c = addStep("C");

        as(alice, put(steps() + "/order"), "{\"stepIds\":[\"" + c + "\",\"" + a + "\",\"" + b + "\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].name").value(org.hamcrest.Matchers.contains("C", "A", "B")))
                .andExpect(jsonPath("$.data[*].position").value(org.hamcrest.Matchers.contains(0, 1, 2)));

        assertThat(names()).containsExactly("C", "A", "B");
        as(alice, get("/api/career/applications/" + app + "/timeline"), null)
                .andExpect(jsonPath("$.data[0].type").value("STEPS_REORDERED"));
    }

    @Test
    void reorderRejectsStaleOrInvalidLists() throws Exception {
        String a = addStep("A");
        String b = addStep("B");

        // Missing a step (e.g. one added in another tab) -> 409, nothing moves.
        as(alice, put(steps() + "/order"), "{\"stepIds\":[\"" + b + "\"]}").andExpect(status().isConflict());
        // Unknown id -> 409.
        as(alice, put(steps() + "/order"), "{\"stepIds\":[\"" + b + "\",\"" + UUID.randomUUID() + "\"]}")
                .andExpect(status().isConflict());
        // Duplicates -> 400.
        as(alice, put(steps() + "/order"), "{\"stepIds\":[\"" + b + "\",\"" + b + "\"]}")
                .andExpect(status().isBadRequest());
        as(alice, put(steps() + "/order"), "{\"stepIds\":[]}").andExpect(status().isBadRequest());

        assertThat(names()).containsExactly("A", "B");

        List<String> ids = new ArrayList<>(List.of(a, b));
        Collections.reverse(ids);
        as(alice, put(steps() + "/order"), "{\"stepIds\":[\"" + ids.get(0) + "\",\"" + ids.get(1) + "\"]}")
                .andExpect(status().isOk());
        assertThat(names()).containsExactly("B", "A");
    }

    // ------------------------------------------------------------------
    // ownership + validation
    // ------------------------------------------------------------------

    @Test
    void anotherUsersStepsAreNotFoundEverywhere() throws Exception {
        String step = addStep("Psychotest");

        as(bob, get(steps()), null).andExpect(status().isNotFound());
        as(bob, post(steps()), "{\"name\":\"X\"}").andExpect(status().isNotFound());
        as(bob, put(steps() + "/" + step), "{\"version\":0,\"name\":\"X\",\"state\":\"FAILED\"}")
                .andExpect(status().isNotFound());
        as(bob, delete(steps() + "/" + step).param("version", "0"), null).andExpect(status().isNotFound());
        as(bob, put(steps() + "/order"), "{\"stepIds\":[\"" + step + "\"]}").andExpect(status().isNotFound());

        // A step id used under another (own) application is not found either.
        String bobsApp = create(bob);
        as(bob, put("/api/career/applications/" + bobsApp + "/steps/" + step),
                "{\"version\":0,\"name\":\"X\",\"state\":\"FAILED\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Step not found"));

        assertThat(names()).containsExactly("Psychotest");
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        as(alice, post(steps()), "{\"name\":\"  \"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.name").exists());
        as(alice, post(steps()), "{\"name\":\"" + "x".repeat(101) + "\"}").andExpect(status().isBadRequest());
        as(alice, post(steps()), "{\"name\":\"A\",\"state\":\"WON\"}").andExpect(status().isBadRequest());
        as(alice, post(steps()), "{\"name\":\"A\",\"note\":\"" + "x".repeat(2001) + "\"}")
                .andExpect(status().isBadRequest());
        as(alice, post(steps()), "{\"name\":\"A\",\"scheduledAt\":\"tomorrow\"}").andExpect(status().isBadRequest());

        String step = addStep("A");
        as(alice, put(steps() + "/" + step), "{\"name\":\"A\",\"state\":\"PASSED\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.version").exists());
        as(alice, delete(steps() + "/" + step), null).andExpect(status().isBadRequest());
        as(alice, delete(steps() + "/not-a-uuid").param("version", "0"), null).andExpect(status().isBadRequest());
    }
}
