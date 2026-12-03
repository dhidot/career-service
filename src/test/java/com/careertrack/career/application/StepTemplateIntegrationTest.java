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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class StepTemplateIntegrationTest {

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
        jdbc.update("delete from step_templates");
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

    private static final String TPL = "/api/career/step-templates";

    private static String json(String name, String... steps) {
        return "{\"version\":0,\"name\":\"" + name + "\",\"stepNames\":[\"" + String.join("\",\"", steps) + "\"]}";
    }

    private String add(UUID user, String name, String... steps) throws Exception {
        String body = as(user, post(TPL), json(name, steps)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private List<String> read(String path, String expression) throws Exception {
        String body = as(alice, get(path), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, expression);
    }

    private String steps() {
        return "/api/career/applications/" + app + "/steps";
    }

    private List<String> stepNames() throws Exception {
        return read(steps(), "$.data[*].name");
    }

    private String apply(String templateId) {
        return "{\"templateId\":\"" + templateId + "\"}";
    }

    @Test
    void createsTrimmedTemplatesSortedByName() throws Exception {
        add(alice, " startup ", " Coding test ", "User interview");
        add(alice, "Bank", "Psychotest");

        assertThat(read(TPL, "$.data[*].name")).containsExactly("Bank", "startup");
        assertThat(read(TPL, "$.data[1].stepNames")).containsExactly("Coding test", "User interview");
    }

    @Test
    void updatesReordersAndNoOpKeepsVersion() throws Exception {
        String id = add(alice, "Bank", "A", "B", "C");
        as(alice, put(TPL + "/" + id), json("Bank", "A", "B", "C")).andExpect(jsonPath("$.data.version").value(0));
        as(alice, put(TPL + "/" + id), json("BANK", "C", "A")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));

        assertThat(read(TPL, "$.data[0].stepNames")).containsExactly("C", "A");
        as(alice, put(TPL + "/" + id), json("Bank", "X")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This template was changed elsewhere. Reload and try again."));
        as(alice, delete(TPL + "/" + id).param("version", "0"), null).andExpect(status().isConflict());
    }

    @Test
    void changingOnlyTheStepsBumpsTheVersionOnce() throws Exception {
        String id = add(alice, "Bank", "A", "B");
        assertThat(jdbc.queryForObject("select version from step_templates where id = ?::uuid", Long.class, id)).isZero();
        as(alice, put(TPL + "/" + id), json("Bank", "B", "A")).andExpect(jsonPath("$.data.version").value(1));
    }

    @Test
    void namesAreUniquePerOwnerIgnoringCase() throws Exception {
        add(alice, "Bank", "A");
        String other = add(alice, "Startup", "A");
        as(alice, post(TPL), json(" bANK ", "A")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You already have a template with this name"));
        as(alice, put(TPL + "/" + other), json("bank", "A")).andExpect(status().isBadRequest());
        add(bob, "Bank", "A");
    }

    @Test
    void applyCopiesStepsAndLaterTemplateChangesDoNotReachTheApplication() throws Exception {
        String id = add(alice, "Bank", "Psychotest", "HR interview");
        as(alice, post(steps()), "{\"name\":\"Existing\"}").andExpect(status().isCreated());

        as(alice, post(steps() + "/from-template"), apply(id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[2].position").value(2))
                .andExpect(jsonPath("$.data[2].state").value("PENDING"));
        as(alice, put(TPL + "/" + id), json("Bank", "Other")).andExpect(status().isOk());
        as(alice, delete(TPL + "/" + id).param("version", "1"), null).andExpect(status().isOk());

        assertThat(stepNames()).containsExactly("Existing", "Psychotest", "HR interview");
        assertThat(read("/api/career/applications/" + app + "/timeline", "$.data[0,1].stepName"))
                .containsExactly("HR interview", "Psychotest");
        assertThat(jdbc.queryForObject("select version from applications where id = ?::uuid", Long.class, app)).isZero();
    }

    @Test
    void applyAddsNothingWhenTheLimitWouldBeExceeded() throws Exception {
        String id = add(alice, "Big", Collections.nCopies(30, "S").toArray(String[]::new));
        as(alice, post(steps()), "{\"name\":\"Existing\"}").andExpect(status().isCreated());

        as(alice, post(steps() + "/from-template"), apply(id)).andExpect(status().isBadRequest());

        assertThat(stepNames()).containsExactly("Existing");
    }

    @Test
    void createsAnApplicationFromATemplateOrNothingAtAll() throws Exception {
        String id = add(alice, "Bank", "A", "B");
        String start = "{\"companyName\":\"C\",\"positionTitle\":\"P\",\"templateId\":\"";
        String body = as(alice, post("/api/career/applications"), start + id + "\"}").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        app = JsonPath.read(body, "$.data.id");
        assertThat(stepNames()).containsExactly("A", "B");

        Integer before = jdbc.queryForObject("select count(*) from applications", Integer.class);
        as(alice, post("/api/career/applications"), start + UUID.randomUUID() + "\"}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Template not found"));
        as(bob, post("/api/career/applications"), start + id + "\"}").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from applications", Integer.class)).isEqualTo(before);
    }

    @Test
    void limitHoldsUnderConcurrentCreates() throws Exception {
        for (int i = 0; i < StepTemplateService.MAX_TEMPLATES - 1; i++) {
            add(alice, "T" + i, "A");
        }
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                String name = "Parallel " + i;
                tasks.add(() -> as(alice, post(TPL), json(name, "A")).andReturn().getResponse().getStatus());
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : pool.invokeAll(tasks)) {
                statuses.add(f.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 400, 400, 400);
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void anotherUsersTemplatesAreNotFoundEverywhere() throws Exception {
        String id = add(alice, "Private", "A");
        as(bob, get(TPL), null).andExpect(jsonPath("$.data").isEmpty());
        as(bob, put(TPL + "/" + id), json("X", "Y")).andExpect(status().isNotFound());
        as(bob, delete(TPL + "/" + id).param("version", "0"), null).andExpect(status().isNotFound());
        as(bob, post(steps() + "/from-template"), apply(id)).andExpect(status().isNotFound());
        String bobsApp = create(bob);
        as(bob, post("/api/career/applications/" + bobsApp + "/steps/from-template"), apply(id))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(TPL)).andExpect(status().isUnauthorized());
        assertThat(read(TPL, "$.data[*].name")).containsExactly("Private");
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        as(alice, post(TPL), json(" ", "A")).andExpect(status().isBadRequest());
        as(alice, post(TPL), json("x".repeat(101), "A")).andExpect(status().isBadRequest());
        as(alice, post(TPL), "{\"name\":\"A\",\"stepNames\":[]}").andExpect(status().isBadRequest());
        as(alice, post(TPL), "{\"name\":\"A\",\"stepNames\":[null]}").andExpect(status().isBadRequest());
        as(alice, post(TPL), json("A", "ok", " ")).andExpect(status().isBadRequest());
        as(alice, post(TPL), json("A", "x".repeat(101))).andExpect(status().isBadRequest());
        as(alice, post(TPL), json("A", "a\\u0000b")).andExpect(status().isBadRequest());
        as(alice, post(TPL), json("A", Collections.nCopies(31, "S").toArray(String[]::new)))
                .andExpect(status().isBadRequest());
        as(alice, post(steps() + "/from-template"), "{}").andExpect(status().isBadRequest());
    }
}
