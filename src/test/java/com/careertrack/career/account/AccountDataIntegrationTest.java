package com.careertrack.career.account;

import com.careertrack.career.cv.CvStorage;
import com.careertrack.career.support.TestAuthServer;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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
class AccountDataIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("career_db").withUsername("test").withPassword("test");

    private static final TestAuthServer auth = TestAuthServer.get();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("careertrack.access-token.jwk-set-uri", auth::jwksUri);
    }

    static class FakeStorage implements CvStorage {
        final Map<String, byte[]> objects = new ConcurrentHashMap<>();
        volatile boolean deletesFailing;

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public void put(String key, byte[] content) {
            objects.put(key, content);
        }

        @Override
        public byte[] get(String key) {
            return objects.get(key);
        }

        @Override
        public void delete(String key) {
            if (deletesFailing) {
                throw new StorageException("down", null);
            }
            objects.remove(key);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        FakeStorage fakeStorage() {
            return new FakeStorage();
        }
    }

    private static final String DRAFT = """
            {"revision":0,"content":{"version":1,"template":"classic",
             "profile":{"fullName":"Rina","headline":"","email":"","phone":"","location":"","links":[]},
             "sections":[]}}""";

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FakeStorage storage;

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        for (String table : List.of("applications", "step_templates", "cv_drafts", "cvs",
                "cv_pending_deletes", "cv_usage")) {
            jdbc.update("delete from " + table);
        }
        storage.objects.clear();
        storage.deletesFailing = false;
    }

    private ResultActions as(UUID user, MockHttpServletRequestBuilder request, String json) throws Exception {
        request.header("Authorization", "Bearer " + auth.accessToken(user));
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    /** One of everything: application, step, note, template, CV builder, CV file. */
    private void fill(UUID user, String company) throws Exception {
        String body = as(user, post("/api/career/applications"),
                "{\"companyName\":\"" + company + "\",\"positionTitle\":\"Backend\",\"status\":\"APPLIED\"}")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String app = JsonPath.read(body, "$.data.id");
        as(user, post("/api/career/applications/" + app + "/steps"), "{\"name\":\"Coding test\"}")
                .andExpect(status().isCreated());
        as(user, post("/api/career/applications/" + app + "/notes"), "{\"body\":\"Ask about the team\"}")
                .andExpect(status().isCreated());
        as(user, post("/api/career/step-templates"),
                "{\"version\":0,\"name\":\"Bank flow\",\"stepNames\":[\"HR\",\"User\"]}")
                .andExpect(status().isCreated());
        as(user, put("/api/career/cv/draft"), DRAFT).andExpect(status().isOk());
        mockMvc.perform(put("/api/career/cv/file").header("Authorization", "Bearer " + auth.accessToken(user))
                        .contentType(MediaType.APPLICATION_PDF).header("X-File-Name", "cv.pdf")
                        .content(("%PDF-1.7\n" + company + "\n%%EOF").getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk());
    }

    private int rows(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    @Test
    void exportHoldsOnlyTheCallersData() throws Exception {
        fill(alice, "Bank A");
        fill(bob, "Bank B");

        as(alice, get("/api/career/account/export"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applications.length()").value(1))
                .andExpect(jsonPath("$.data.applications[0].company_name").value("Bank A"))
                .andExpect(jsonPath("$.data.applications[0].owner_user_id").doesNotExist())
                .andExpect(jsonPath("$.data.steps[0].name").value("Coding test"))
                .andExpect(jsonPath("$.data.notes[0].body").value("Ask about the team"))
                .andExpect(jsonPath("$.data.history.length()").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.data.stepTemplates[0].name").value("Bank flow"))
                .andExpect(jsonPath("$.data.stepTemplates[0].steps[1]").value("User"))
                .andExpect(jsonPath("$.data.cvBuilder.content.profile.fullName").value("Rina"))
                .andExpect(jsonPath("$.data.cv.fileName").value("cv.pdf"))
                .andExpect(jsonPath("$.data.cv.objectKey").doesNotExist());
    }

    @Test
    void exportOfANewUserIsEmptyNotAnError() throws Exception {
        as(alice, get("/api/career/account/export"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applications.length()").value(0))
                .andExpect(jsonPath("$.data.stepTemplates.length()").value(0))
                .andExpect(jsonPath("$.data.cv").doesNotExist());
    }

    @Test
    void deleteRemovesEverythingOfTheCallerAndNothingElse() throws Exception {
        fill(alice, "Bank A");
        fill(bob, "Bank B");

        as(alice, delete("/api/career/account"), null).andExpect(status().isOk());

        // Only Bob's rows are left.
        for (String table : List.of("applications", "application_steps", "application_notes",
                "application_events", "step_templates", "cv_drafts", "cvs")) {
            assertThat(rows(table + " where owner_user_id = '" + alice + "'")).as(table).isZero();
            assertThat(rows(table + " where owner_user_id = '" + bob + "'")).as(table).isPositive();
        }
        assertThat(rows("step_template_items")).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from cv_usage where scope = ?", Integer.class,
                alice.toString())).isZero();
        // Alice's file is gone from storage; Bob's is still there.
        assertThat(storage.objects).hasSize(1);
        assertThat(rows("cv_pending_deletes")).isZero();

        as(alice, get("/api/career/account/export"), null)
                .andExpect(jsonPath("$.data.applications.length()").value(0));
        as(bob, get("/api/career/account/export"), null)
                .andExpect(jsonPath("$.data.applications.length()").value(1));
    }

    @Test
    void deletingTwiceIsFine() throws Exception {
        fill(alice, "Bank A");
        as(alice, delete("/api/career/account"), null).andExpect(status().isOk());
        as(alice, delete("/api/career/account"), null).andExpect(status().isOk());
    }

    @Test
    void ifStorageIsDownTheFileIsDeletedLater() throws Exception {
        fill(alice, "Bank A");
        storage.deletesFailing = true;

        as(alice, delete("/api/career/account"), null).andExpect(status().isOk());
        assertThat(rows("cvs")).isZero();
        assertThat(rows("cv_pending_deletes")).isEqualTo(1);
        assertThat(storage.objects).hasSize(1);
    }

    @Test
    void needsAToken() throws Exception {
        mockMvc.perform(get("/api/career/account/export")).andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/career/account")).andExpect(status().isUnauthorized());
    }
}
