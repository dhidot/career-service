package com.careertrack.career.cv;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CvIntegrationTest {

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
        volatile boolean available = true;
        volatile boolean failing;
        volatile boolean deletesFailing;
        volatile int calls;

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public synchronized void put(String key, byte[] content) {
            calls++;
            objects.put(key, content);
            // Fails after storing: the worst case, a lost answer.
            if (failing) {
                throw new StorageException("down", null);
            }
        }

        @Override
        public synchronized byte[] get(String key) {
            calls++;
            if (!objects.containsKey(key)) {
                throw new StorageException("missing", null);
            }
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

    @Autowired private MockMvc mockMvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FakeStorage storage;
    @Autowired private CvService service;

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        jdbc.update("delete from cvs");
        jdbc.update("delete from cv_pending_deletes");
        jdbc.update("delete from cv_usage");
        storage.objects.clear();
        storage.available = true;
        storage.failing = false;
        storage.deletesFailing = false;
        storage.calls = 0;
    }

    private static byte[] pdf(String text) {
        return ("%PDF-1.7\n" + text + "\n%%EOF").getBytes(StandardCharsets.UTF_8);
    }

    private ResultActions as(UUID user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + auth.accessToken(user)));
    }

    private ResultActions upload(UUID user, byte[] body) throws Exception {
        return as(user, put("/api/career/cv/file").contentType(MediaType.APPLICATION_PDF)
                .header("X-File-Name", "CV%20Saya.pdf").content(body));
    }

    private int pending() {
        return jdbc.queryForObject("select count(*) from cv_pending_deletes", Integer.class);
    }

    @Test
    void uploadsDescribesAndDownloads() throws Exception {
        as(alice, get("/api/career/cv")).andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());
        as(alice, get("/api/career/cv/file")).andExpect(status().isNotFound());

        upload(alice, pdf("one")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fileName").value("CV Saya.pdf"))
                .andExpect(jsonPath("$.data.objectKey").doesNotExist());
        as(alice, get("/api/career/cv")).andExpect(jsonPath("$.data.sizeBytes").value(pdf("one").length));
        as(alice, get("/api/career/cv/file")).andExpect(status().isOk())
                .andExpect(content().bytes(pdf("one")))
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    @Test
    void everyUserSeesOnlyTheirOwn() throws Exception {
        upload(alice, pdf("alice"));
        String id = JsonPath.read(as(alice, get("/api/career/cv")).andReturn().getResponse().getContentAsString(),
                "$.data.id");

        as(bob, get("/api/career/cv")).andExpect(jsonPath("$.data").doesNotExist());
        as(bob, get("/api/career/cv/file")).andExpect(status().isNotFound());
        as(bob, delete("/api/career/cv").param("id", id)).andExpect(status().isNotFound());
        upload(bob, pdf("bob")).andExpect(status().isOk());
        as(alice, get("/api/career/cv/file")).andExpect(content().bytes(pdf("alice")));

        mockMvc.perform(get("/api/career/cv/file")).andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/career/cv/file").contentType(MediaType.APPLICATION_PDF).content(pdf("x")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void replacingRemovesTheOldFile() throws Exception {
        upload(alice, pdf("one"));
        upload(alice, pdf("two")).andExpect(status().isOk());

        assertThat(storage.objects).hasSize(1);
        assertThat(pending()).isZero();
        as(alice, get("/api/career/cv/file")).andExpect(content().bytes(pdf("two")));
    }

    @Test
    void deletesOnlyTheVersionTheUserSaw() throws Exception {
        upload(alice, pdf("one"));
        as(alice, delete("/api/career/cv").param("id", UUID.randomUUID().toString())).andExpect(status().isConflict());
        String id = JsonPath.read(as(alice, get("/api/career/cv")).andReturn().getResponse().getContentAsString(),
                "$.data.id");
        as(alice, delete("/api/career/cv").param("id", id)).andExpect(status().isOk());
        assertThat(storage.objects).isEmpty();
        as(alice, delete("/api/career/cv").param("id", id)).andExpect(status().isNotFound());
    }

    @Test
    void rejectsBadFilesWithoutTouchingStorageButCountsThem() throws Exception {
        upload(alice, new byte[0]).andExpect(status().isBadRequest());
        upload(alice, "hello".getBytes()).andExpect(status().isBadRequest());
        as(alice, put("/api/career/cv/file").contentType(MediaType.TEXT_HTML).content(pdf("x")))
                .andExpect(status().isUnsupportedMediaType());
        upload(alice, new byte[CvRules.MAX_BYTES + 1]).andExpect(status().is(413));

        assertThat(storage.calls).isZero();
        assertThat(jdbc.queryForObject("select used from cv_usage where scope = ?", Integer.class, alice.toString()))
                .isEqualTo(2);
    }

    @Test
    void acceptsExactlyTwoMegabytes() throws Exception {
        byte[] body = new byte[CvRules.MAX_BYTES];
        System.arraycopy(pdf(""), 0, body, 0, 9);
        System.arraycopy("%%EOF".getBytes(), 0, body, body.length - 5, 5);
        upload(alice, body).andExpect(status().isOk());
    }

    @Test
    void limitsUploadsAndDownloadsPerUserAndDay() throws Exception {
        for (int i = 0; i < CvService.UPLOADS_PER_USER; i++) {
            upload(alice, pdf("n" + i)).andExpect(status().isOk());
        }
        upload(alice, pdf("more")).andExpect(status().isTooManyRequests());
        upload(bob, pdf("bob")).andExpect(status().isOk());

        for (int i = 0; i < CvService.DOWNLOADS_PER_USER; i++) {
            as(alice, get("/api/career/cv/file")).andExpect(status().isOk());
        }
        int calls = storage.calls;
        as(alice, get("/api/career/cv/file")).andExpect(status().isTooManyRequests());
        assertThat(storage.calls).isEqualTo(calls);

        jdbc.update("update cv_usage set day = day - 1");
        upload(alice, pdf("tomorrow")).andExpect(status().isOk());
    }

    @Test
    void limitsEveryoneTogether() throws Exception {
        upload(alice, pdf("a"));
        jdbc.update("update cv_usage set used = ? where scope = 'all'", CvService.UPLOADS_ALL);
        upload(bob, pdf("b")).andExpect(status().isTooManyRequests());
        // The refused request did not use up Bob's own limit.
        assertThat(jdbc.queryForObject("select count(*) from cv_usage where scope = ?", Integer.class, bob.toString()))
                .isZero();
    }

    @Test
    void refusesWhenTheTotalIsFull() throws Exception {
        jdbc.update("insert into cv_pending_deletes values ('cv/x', ?, now() + interval '1 hour')",
                CvService.MAX_STORED_BYTES - 5);
        upload(alice, pdf("a")).andExpect(status().isServiceUnavailable());
        assertThat(storage.calls).isZero();
    }

    @Test
    void aFailedReplacementKeepsTheOldCvAndLeavesNoFileBehind() throws Exception {
        upload(alice, pdf("one"));
        storage.failing = true;
        upload(alice, pdf("two")).andExpect(status().isServiceUnavailable());
        storage.failing = false;

        as(alice, get("/api/career/cv/file")).andExpect(content().bytes(pdf("one")));
        assertThat(storage.objects).hasSize(2);
        service.cleanUp();
        assertThat(storage.objects).hasSize(2); // Still inside the grace period.
        jdbc.update("update cv_pending_deletes set due_at = now() - interval '1 minute'");
        service.cleanUp();
        assertThat(storage.objects).hasSize(1);
        as(alice, get("/api/career/cv/file")).andExpect(content().bytes(pdf("one")));
    }

    @Test
    void aFailedDeleteIsRetriedLater() throws Exception {
        upload(alice, pdf("one"));
        storage.deletesFailing = true;
        upload(alice, pdf("two")).andExpect(status().isOk());
        assertThat(pending()).isEqualTo(1);
        storage.deletesFailing = false;
        service.cleanUp();
        assertThat(pending()).isZero();
        assertThat(storage.objects).hasSize(1);
    }

    @Test
    void doesNotServeAChangedFile() throws Exception {
        upload(alice, pdf("one"));
        storage.objects.replaceAll((key, value) -> pdf("evil"));
        as(alice, get("/api/career/cv/file")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void saysWhenStorageIsOff() throws Exception {
        storage.available = false;
        as(alice, get("/api/career/cv")).andExpect(status().isOk());
        upload(alice, pdf("a")).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("select count(*) from cv_usage", Integer.class)).isZero();
    }

    @Test
    void parallelUploadsStayInsideTheLimitAndLeaveOneFile() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                byte[] body = pdf("p" + i);
                tasks.add(() -> upload(alice, body).andReturn().getResponse().getStatus());
            }
            int ok = 0;
            for (Future<Integer> result : pool.invokeAll(tasks)) {
                ok += result.get() == 200 ? 1 : 0;
            }
            assertThat(ok).isEqualTo(CvService.UPLOADS_PER_USER);
        } finally {
            pool.shutdown();
        }
        service.cleanUp();
        assertThat(storage.objects).hasSize(1);
        assertThat(pending()).isZero();
        as(alice, get("/api/career/cv/file")).andExpect(status().isOk());
    }
}
