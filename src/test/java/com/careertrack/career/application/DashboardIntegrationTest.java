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

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
class DashboardIntegrationTest {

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

    private static String daysAgo(int days) {
        return LocalDate.now(ZoneOffset.UTC).minusDays(days).toString();
    }

    @Test
    void newUserGetsZerosAndNoRate() throws Exception {
        as(alice, get("/api/career/dashboard"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pipeline", hasSize(7)))
                .andExpect(jsonPath("$.data.pipeline[*].count").value(contains(0, 0, 0, 0, 0, 0, 0)))
                .andExpect(jsonPath("$.data.active").value(0))
                .andExpect(jsonPath("$.data.response.sent").value(0))
                .andExpect(jsonPath("$.data.response.rate").doesNotExist())
                .andExpect(jsonPath("$.data.upcoming", hasSize(0)))
                .andExpect(jsonPath("$.data.upcomingDays").value(14))
                .andExpect(jsonPath("$.data.recentActivity", hasSize(0)));
    }

    @Test
    void pipelineAndHeadlineCountsUseActiveApplicationsOnly() throws Exception {
        create(alice, "W", "WISHLIST", null);
        create(alice, "A1", "APPLIED", null);
        create(alice, "A2", "APPLIED", null);
        create(alice, "P", "IN_PROCESS", null);
        create(alice, "O", "OFFER", null);
        archive(alice, create(alice, "Old offer", "OFFER", null));
        create(bob, "Bob", "OFFER", null);

        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.pipeline[*].status").value(contains(
                        "WISHLIST", "APPLIED", "IN_PROCESS", "OFFER", "ACCEPTED", "REJECTED", "WITHDRAWN")))
                .andExpect(jsonPath("$.data.pipeline[*].count").value(contains(1, 2, 1, 1, 0, 0, 0)))
                .andExpect(jsonPath("$.data.active").value(5))
                .andExpect(jsonPath("$.data.inProgress").value(3))
                .andExpect(jsonPath("$.data.offers").value(1));
    }

    @Test
    void responseRateCountsSentApplicationsIncludingArchived() throws Exception {
        create(alice, "A1", "APPLIED", null);
        create(alice, "A2", "APPLIED", null);
        create(alice, "P", "IN_PROCESS", null);
        archive(alice, create(alice, "R", "REJECTED", null));
        create(alice, "Never sent", "WISHLIST", null);
        create(alice, "Withdrawn", "WITHDRAWN", null);

        // Sent: A1, A2, P, R = 4. Responded: P, R = 2.
        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.response.sent").value(4))
                .andExpect(jsonPath("$.data.response.responded").value(2))
                .andExpect(jsonPath("$.data.response.rate").value(0.5));
    }

    @Test
    void appliedLast7DaysUsesTheAppliedDateOrTheCreationDay() throws Exception {
        create(alice, "Three days ago", "APPLIED", daysAgo(3));
        create(alice, "Six days ago", "APPLIED", daysAgo(6));
        create(alice, "Ten days ago", "APPLIED", daysAgo(10));
        create(alice, "No date, created today", "IN_PROCESS", null);
        create(alice, "Wishlist", "WISHLIST", daysAgo(1));

        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.appliedLast7Days").value(3));
    }

    @Test
    void upcomingShowsTheNextScheduledOpenStepsOfActiveApplications() throws Exception {
        Instant now = Instant.now();
        String bank = create(alice, "Bank B", "IN_PROCESS", null);
        step(alice, bank, "User interview", "PENDING", now.plus(Duration.ofDays(3)));
        step(alice, bank, "HR interview", "IN_PROGRESS", now.plus(Duration.ofHours(20)));
        step(alice, bank, "Past psychotest", "PENDING", now.minus(Duration.ofDays(1)));
        step(alice, bank, "Far away", "PENDING", now.plus(Duration.ofDays(20)));
        step(alice, bank, "Already passed", "PASSED", now.plus(Duration.ofDays(2)));
        step(alice, bank, "No schedule", "PENDING", null);
        String old = create(alice, "Archived Co", "IN_PROCESS", null);
        step(alice, old, "Hidden", "PENDING", now.plus(Duration.ofDays(1)));
        archive(alice, old);
        String bobs = create(bob, "Bob Co", "IN_PROCESS", null);
        step(bob, bobs, "Bob's interview", "PENDING", now.plus(Duration.ofDays(1)));

        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.upcomingTotal").value(2))
                .andExpect(jsonPath("$.data.upcoming[*].stepName").value(contains("HR interview", "User interview")))
                .andExpect(jsonPath("$.data.upcoming[0].companyName").value("Bank B"))
                .andExpect(jsonPath("$.data.upcoming[0].applicationId").value(bank))
                .andExpect(jsonPath("$.data.upcoming[0].state").value("IN_PROGRESS"));
    }

    @Test
    void upcomingListsFiveButReportsTheTotal() throws Exception {
        Instant now = Instant.now();
        String app = create(alice, "Busy Co", "IN_PROCESS", null);
        for (int i = 1; i <= 7; i++) {
            step(alice, app, "Round " + i, "PENDING", now.plus(Duration.ofHours(i)));
        }

        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.upcoming", hasSize(5)))
                .andExpect(jsonPath("$.data.upcoming[0].stepName").value("Round 1"))
                .andExpect(jsonPath("$.data.upcomingTotal").value(7));
    }

    @Test
    void recentActivityIsNewestFirstAcrossApplicationsAndOwnerScoped() throws Exception {
        String a = create(alice, "Bank B", "APPLIED", null);
        create(alice, "Startup C", "WISHLIST", null);
        as(alice, patch("/api/career/applications/" + a + "/status"), "{\"version\":0,\"status\":\"IN_PROCESS\"}")
                .andExpect(status().isOk());
        create(bob, "Bob Co", "APPLIED", null);

        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.recentActivity", hasSize(3)))
                .andExpect(jsonPath("$.data.recentActivity[0].type").value("STATUS_CHANGED"))
                .andExpect(jsonPath("$.data.recentActivity[0].companyName").value("Bank B"))
                .andExpect(jsonPath("$.data.recentActivity[0].toStatus").value("IN_PROCESS"))
                .andExpect(jsonPath("$.data.recentActivity[1].companyName").value("Startup C"))
                .andExpect(jsonPath("$.data.recentActivity[*].companyName").value(
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("Bob Co"))));
    }

    @Test
    void recentActivityIsLimitedToSix() throws Exception {
        for (int i = 0; i < 8; i++) {
            create(alice, "Co " + i, "APPLIED", null);
        }
        as(alice, get("/api/career/dashboard"), null)
                .andExpect(jsonPath("$.data.recentActivity", hasSize(6)))
                .andExpect(jsonPath("$.data.recentActivity[0].companyName").value("Co 7"));
    }

    @Test
    void queryCountIsFixedWhateverTheNumberOfApplications() throws Exception {
        long small = dashboardQueries(2);
        jdbc.update("delete from applications");
        long large = dashboardQueries(12);
        assertThat(large).isEqualTo(small);
    }

    private long dashboardQueries(int count) throws Exception {
        Instant now = Instant.now();
        for (int i = 0; i < count; i++) {
            String app = create(alice, "Co " + i, i % 2 == 0 ? "APPLIED" : "IN_PROCESS", null);
            step(alice, app, "Interview", "PENDING", now.plus(Duration.ofHours(i + 1)));
        }
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        as(alice, get("/api/career/dashboard"), null).andExpect(status().isOk());
        return stats.getPrepareStatementCount();
    }

    @Test
    void requiresAToken() throws Exception {
        mockMvc.perform(get("/api/career/dashboard")).andExpect(status().isUnauthorized());
    }
}
