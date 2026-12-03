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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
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
class ApplicationNoteIntegrationTest {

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

    private String notes() {
        return "/api/career/applications/" + app + "/notes";
    }

    private String addNote(String text) throws Exception {
        String body = as(alice, post(notes()), "{\"body\":\"" + text + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private List<String> bodies() throws Exception {
        String body = as(alice, get(notes()), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data[*].body");
    }

    @Test
    void addsNotesNewestFirstAndKeepsLineBreaks() throws Exception {
        as(alice, post(notes()), "{\"body\":\"  line 1\\n\\n<b>line 2</b>  \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.body").value("line 1\n\n<b>line 2</b>"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.createdAt").exists())
                .andExpect(jsonPath("$.data.ownerUserId").doesNotExist());
        addNote("second");
        assertThat(bodies()).containsExactly("second", "line 1\n\n<b>line 2</b>");
    }

    @Test
    void updatesAndNoOpKeepsVersion() throws Exception {
        String id = addNote("old");
        as(alice, put(notes() + "/" + id), "{\"version\":0,\"body\":\" old \"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(0));
        as(alice, put(notes() + "/" + id), "{\"version\":0,\"body\":\"new\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
        assertThat(bodies()).containsExactly("new");
    }

    @Test
    void staleVersionIs409() throws Exception {
        String id = addNote("a");
        as(alice, put(notes() + "/" + id), "{\"version\":0,\"body\":\"b\"}").andExpect(status().isOk());
        as(alice, put(notes() + "/" + id), "{\"version\":0,\"body\":\"c\"}").andExpect(status().isConflict());
        as(alice, delete(notes() + "/" + id).param("version", "0"), null).andExpect(status().isConflict());
        assertThat(bodies()).containsExactly("b");
    }

    @Test
    void removesNote() throws Exception {
        String id = addNote("a");
        as(alice, delete(notes() + "/" + id).param("version", "0"), null).andExpect(status().isOk());
        assertThat(bodies()).isEmpty();
        as(alice, delete(notes() + "/" + id).param("version", "0"), null).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Note not found"));
    }

    @Test
    void touchesApplicationButNotItsVersionOrTimeline() throws Exception {
        jdbc.update("update applications set updated_at = now() - interval '1 day' where id = ?::uuid", app);
        addNote("a");
        assertThat(jdbc.queryForObject(
                "select updated_at > now() - interval '1 hour' from applications where id = ?::uuid",
                Boolean.class, app)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from application_events where application_id = ?::uuid",
                Integer.class, app)).isEqualTo(1);
        as(alice, patch("/api/career/applications/" + app + "/status"), "{\"version\":0,\"status\":\"REJECTED\"}")
                .andExpect(status().isOk());
    }

    @Test
    void limitHoldsUnderConcurrentAdds() throws Exception {
        jdbc.update("""
                insert into application_notes (id, application_id, owner_user_id, body, created_at, updated_at)
                select gen_random_uuid(), ?::uuid, ?, 'n', now(), now() from generate_series(1, 99)""", app, alice);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                tasks.add(() -> as(alice, post(notes()), "{\"body\":\"x\"}").andReturn().getResponse().getStatus());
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
    void anotherUsersNotesAreNotFoundEverywhere() throws Exception {
        String id = addNote("private");
        as(bob, get(notes()), null).andExpect(status().isNotFound());
        as(bob, post(notes()), "{\"body\":\"x\"}").andExpect(status().isNotFound());
        String[] bases = {notes(), "/api/career/applications/" + create(bob) + "/notes"};
        for (String base : bases) {
            as(bob, put(base + "/" + id), "{\"version\":0,\"body\":\"x\"}").andExpect(status().isNotFound());
            as(bob, delete(base + "/" + id).param("version", "0"), null).andExpect(status().isNotFound());
        }
        mockMvc.perform(get(notes())).andExpect(status().isUnauthorized());
        assertThat(bodies()).containsExactly("private");
    }

    @Test
    void rejectsInvalidInput() throws Exception {
        as(alice, post(notes()), "{\"body\":\" \\n \"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.body").exists());
        as(alice, post(notes()), "{}").andExpect(status().isBadRequest());
        as(alice, post(notes()), "{\"body\":\"a\\u0000b\"}").andExpect(status().isBadRequest());
        as(alice, post(notes()), "{\"body\":\"" + "x".repeat(5001) + "\"}").andExpect(status().isBadRequest());
        String id = addNote("x".repeat(5000));
        as(alice, put(notes() + "/" + id), "{\"body\":\"a\"}").andExpect(status().isBadRequest());
        as(alice, delete(notes() + "/" + id), null).andExpect(status().isBadRequest());
        as(alice, delete(notes() + "/nope").param("version", "0"), null).andExpect(status().isBadRequest());
    }
}
