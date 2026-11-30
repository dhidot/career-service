package com.careertrack.career.application;

import com.careertrack.career.support.TestAuthServer;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@Testcontainers
class BoardIntegrationTest {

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
    @Autowired private EntityManagerFactory emf;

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

    private String create(UUID user, String company, String status) throws Exception {
        String body = as(user, post("/api/career/applications"),
                "{\"companyName\":\"" + company + "\",\"positionTitle\":\"Backend\",\"status\":\"" + status + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    private String step(UUID user, String app, String name, String state) throws Exception {
        String body = as(user, post("/api/career/applications/" + app + "/steps"),
                "{\"name\":\"" + name + "\",\"state\":\"" + state + "\"}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    @Test
    void groupsActiveApplicationsByStatusInStatusOrder() throws Exception {
        create(alice, "A1", "APPLIED");
        create(alice, "A2", "APPLIED");
        create(alice, "O1", "OFFER");
        String archived = create(alice, "Old", "APPLIED");
        as(alice, post("/api/career/applications/" + archived + "/archive"), "{\"version\":0,\"archived\":true}")
                .andExpect(status().isOk());
        create(bob, "Bob Co", "APPLIED");

        as(alice, get("/api/career/applications/board"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.perColumn").value(50))
                .andExpect(jsonPath("$.data.columns[*].status").value(contains(
                        "WISHLIST", "APPLIED", "IN_PROCESS", "OFFER", "ACCEPTED", "REJECTED", "WITHDRAWN")))
                .andExpect(jsonPath("$.data.columns[0].total").value(0))
                .andExpect(jsonPath("$.data.columns[0].items", hasSize(0)))
                // Archived and Bob's applications are not on Alice's board.
                .andExpect(jsonPath("$.data.columns[1].total").value(2))
                .andExpect(jsonPath("$.data.columns[1].items[*].companyName").value(contains("A2", "A1")))
                .andExpect(jsonPath("$.data.columns[3].items[0].companyName").value("O1"));
    }

    @Test
    void cardsCarryTheStepSummary() throws Exception {
        String app = create(alice, "Bank B", "IN_PROCESS");
        step(alice, app, "Psychotest", "PASSED");
        step(alice, app, "HR interview", "IN_PROGRESS");
        step(alice, app, "User interview", "PENDING");
        String failedApp = create(alice, "Startup C", "IN_PROCESS");
        step(alice, failedApp, "Coding test", "FAILED");
        create(alice, "No steps", "IN_PROCESS");

        String body = as(alice, get("/api/career/applications/board"), null)
                .andReturn().getResponse().getContentAsString();

        assertThat((List<Object>) JsonPath.read(body,
                "$.data.columns[2].items[?(@.companyName=='Bank B')].progress.kind")).containsExactly("ACTIVE");
        assertThat((List<Object>) JsonPath.read(body,
                "$.data.columns[2].items[?(@.companyName=='Bank B')].progress.stepName")).containsExactly("HR interview");
        assertThat((List<Object>) JsonPath.read(body,
                "$.data.columns[2].items[?(@.companyName=='Bank B')].progress.done")).containsExactly(1);
        assertThat((List<Object>) JsonPath.read(body,
                "$.data.columns[2].items[?(@.companyName=='Bank B')].progress.total")).containsExactly(3);
        assertThat((List<Object>) JsonPath.read(body,
                "$.data.columns[2].items[?(@.companyName=='Startup C')].progress.kind")).containsExactly("STOPPED");
        assertThat((List<Object>) JsonPath.read(body,
                "$.data.columns[2].items[?(@.companyName=='No steps')].progress")).containsExactly((Object) null);
    }

    @Test
    void theListCarriesTheStepSummaryToo() throws Exception {
        String app = create(alice, "Bank B", "IN_PROCESS");
        step(alice, app, "Psychotest", "PENDING");

        as(alice, get("/api/career/applications"), null)
                .andExpect(jsonPath("$.data.items[0].progress.kind").value("NEXT"))
                .andExpect(jsonPath("$.data.items[0].progress.stepName").value("Psychotest"));
    }

    @Test
    void limitsCardsPerColumnButReportsTheTotal() throws Exception {
        for (int i = 0; i < 4; i++) {
            create(alice, "C" + i, "APPLIED");
        }

        as(alice, get("/api/career/applications/board").param("perColumn", "2"), null)
                .andExpect(jsonPath("$.data.columns[1].total").value(4))
                .andExpect(jsonPath("$.data.columns[1].items", hasSize(2)))
                .andExpect(jsonPath("$.data.columns[1].items[*].companyName").value(contains("C3", "C2")));

        as(alice, get("/api/career/applications/board").param("perColumn", "0"), null)
                .andExpect(status().isBadRequest());
        as(alice, get("/api/career/applications/board").param("perColumn", "101"), null)
                .andExpect(status().isBadRequest());
    }

    @Test
    void movingACardIsAStatusChangeWithTheCardVersion() throws Exception {
        String app = create(alice, "Bank B", "APPLIED");

        String board = as(alice, get("/api/career/applications/board"), null)
                .andReturn().getResponse().getContentAsString();
        int version = JsonPath.read(board, "$.data.columns[1].items[0].version");

        as(alice, patch("/api/career/applications/" + app + "/status"),
                "{\"version\":" + version + ",\"status\":\"IN_PROCESS\"}")
                .andExpect(status().isOk());
        as(alice, get("/api/career/applications/board"), null)
                .andExpect(jsonPath("$.data.columns[1].total").value(0))
                .andExpect(jsonPath("$.data.columns[2].items[0].companyName").value("Bank B"));
    }

    @Test
    void queryCountDoesNotGrowWithTheNumberOfCards() throws Exception {
        long small = boardQueries(3);
        jdbc.update("delete from applications");
        long large = boardQueries(15);

        // count + one query per non-empty status + one for all steps:
        // independent of how many cards each column holds.
        assertThat(large).isEqualTo(small);
    }

    private long boardQueries(int cards) throws Exception {
        String[] statuses = {"APPLIED", "IN_PROCESS", "OFFER"};
        for (int i = 0; i < cards; i++) {
            String app = create(alice, "Co " + i, statuses[i % 3]);
            step(alice, app, "Step", "IN_PROGRESS");
        }
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        as(alice, get("/api/career/applications/board"), null).andExpect(status().isOk());
        return stats.getPrepareStatementCount();
    }

    @Test
    void requiresAToken() throws Exception {
        mockMvc.perform(get("/api/career/applications/board")).andExpect(status().isUnauthorized());
    }
}
