package com.careertrack.career.cv;

import com.careertrack.career.support.TestAuthServer;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CvDraftIntegrationTest {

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

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc.update("delete from cv_drafts");
        jdbc.update("delete from cv_usage");
    }

    private static final String CONTENT = """
            {"version":1,"template":"classic",
             "profile":{"fullName":"Rina","headline":"Backend Engineer","email":"rina@example.com",
                        "phone":"","location":"Bandung","links":["github.com/rina"]},
             "sections":[
               {"id":"s1","kind":"summary","title":"Summary","hidden":false,"text":"Builds **APIs**.\\nLikes tests."},
               {"id":"s2","kind":"experience","title":"Experience","hidden":false,"items":[
                 {"id":"i1","title":"Engineer","org":"PT Contoh","location":"Jakarta","start":"2024-03",
                  "current":true,"bullets":["Cut response time by _70%_"]}]},
               {"id":"s3","kind":"skills","title":"Skills","hidden":true,"items":[
                 {"id":"i2","label":"Languages","value":"Java, SQL"}]}]}""";

    private static String body(int revision, String content) {
        return "{\"revision\":" + revision + ",\"content\":" + content + "}";
    }

    private ResultActions as(UUID user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + auth.accessToken(user)));
    }

    private ResultActions save(UUID user, String body) throws Exception {
        return as(user, put("/api/career/cv/draft").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void savesAndReadsBack() throws Exception {
        as(alice, get("/api/career/cv/draft")).andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());

        save(alice, body(0, CONTENT)).andExpect(status().isOk()).andExpect(jsonPath("$.data.revision").value(1));

        as(alice, get("/api/career/cv/draft")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revision").value(1))
                .andExpect(jsonPath("$.data.content.profile.fullName").value("Rina"))
                .andExpect(jsonPath("$.data.content.sections[0].text").value("Builds **APIs**.\nLikes tests."))
                .andExpect(jsonPath("$.data.content.sections[1].items[0].current").value(true))
                // Missing parts come back filled in, so the editor never sees null.
                .andExpect(jsonPath("$.data.content.sections[1].items[0].end").value(""))
                .andExpect(jsonPath("$.data.content.sections[2].hidden").value(true))
                .andExpect(jsonPath("$.data.content.sections[2].items[0].bullets").isEmpty());

        save(alice, body(1, CONTENT.replace("Rina", "Rina K"))).andExpect(jsonPath("$.data.revision").value(2));
        as(alice, get("/api/career/cv/draft")).andExpect(jsonPath("$.data.content.profile.fullName").value("Rina K"));
    }

    @Test
    void anOlderRevisionIsRefused() throws Exception {
        save(alice, body(0, CONTENT));
        save(alice, body(1, CONTENT)).andExpect(status().isOk());

        // A second tab still on revision 1, or a first save while a draft exists.
        save(alice, body(1, CONTENT)).andExpect(status().isConflict());
        save(alice, body(0, CONTENT)).andExpect(status().isConflict());
        // A revision that was never handed out.
        save(bob, body(5, CONTENT)).andExpect(status().isConflict());

        as(alice, get("/api/career/cv/draft")).andExpect(jsonPath("$.data.revision").value(2));
    }

    @Test
    void everyUserSeesOnlyTheirOwn() throws Exception {
        save(alice, body(0, CONTENT));

        as(bob, get("/api/career/cv/draft")).andExpect(jsonPath("$.data").doesNotExist());
        save(bob, body(0, CONTENT.replace("Rina", "Bob"))).andExpect(status().isOk());
        as(alice, get("/api/career/cv/draft")).andExpect(jsonPath("$.data.content.profile.fullName").value("Rina"));

        mockMvc.perform(get("/api/career/cv/draft")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/career/cv/draft").contentType(MediaType.APPLICATION_JSON).content(body(0, CONTENT)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refusesBrokenOrOversizedDrafts() throws Exception {
        save(alice, "{not json").andExpect(status().isBadRequest());
        save(alice, body(0, CONTENT.replace("\"version\":1", "\"version\":2"))).andExpect(status().isBadRequest());
        save(alice, body(0, CONTENT.replace("\"kind\":\"skills\"", "\"kind\":\"photo\"")))
                .andExpect(status().isBadRequest());
        save(alice, body(0, CONTENT.replace("\"id\":\"i2\"", "\"id\":\"i1\""))).andExpect(status().isBadRequest());
        save(alice, body(-1, CONTENT)).andExpect(status().isBadRequest());
        as(alice, put("/api/career/cv/draft").contentType(MediaType.TEXT_PLAIN).content(body(0, CONTENT)))
                .andExpect(status().isUnsupportedMediaType());

        String huge = CONTENT.replace("Java, SQL", "x".repeat(300_000));
        save(alice, body(0, huge)).andExpect(status().isPayloadTooLarge());

        as(alice, get("/api/career/cv/draft")).andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void storedSizeIsLimitedEvenWhenEachPartFits() throws Exception {
        // Two full sections (15 items x 8 points x 300 characters): every part fits, the whole does not.
        StringBuilder sections = new StringBuilder();
        String point = "\"" + "p".repeat(CvDraftRules.MAX_LINE) + "\"";
        String points = String.join(",", java.util.Collections.nCopies(CvDraftRules.MAX_BULLETS, point));
        for (int s = 0; s < 2; s++) {
            StringBuilder items = new StringBuilder();
            for (int i = 0; i < CvDraftRules.MAX_ITEMS; i++) {
                if (i > 0) items.append(',');
                items.append("{\"id\":\"i").append(s).append('_').append(i).append("\",\"bullets\":[")
                        .append(points).append("]}");
            }
            if (s > 0) sections.append(',');
            sections.append("{\"id\":\"s").append(s).append("\",\"kind\":\"experience\",\"title\":\"X\",\"items\":[")
                    .append(items).append("]}");
        }
        String content = "{\"version\":1,\"template\":\"classic\",\"sections\":[" + sections + "]}";

        save(alice, body(0, content)).andExpect(status().isPayloadTooLarge());
    }

    @Test
    void savesAreLimitedPerDay() throws Exception {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        jdbc.update("insert into cv_usage (scope, kind, day, used) values (?, 'DRAFT', ?::date, ?)",
                alice.toString(), today, CvDraftService.SAVES_PER_DAY);

        save(alice, body(0, CONTENT)).andExpect(status().isTooManyRequests());
        save(bob, body(0, CONTENT)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from cv_drafts", Integer.class)).isEqualTo(1);
    }
}
