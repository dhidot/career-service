package com.careertrack.career.cv;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class R2CvStorageTest {

    private HttpServer server;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private volatile String authorization;
    private volatile int forced;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", exchange -> {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            String path = exchange.getRequestURI().getPath();
            byte[] body = exchange.getRequestBody().readAllBytes();
            byte[] answer = new byte[0];
            int status = 200;
            switch (exchange.getRequestMethod()) {
                case "PUT" -> objects.put(path, body);
                case "DELETE" -> status = objects.remove(path) == null ? 404 : 204;
                default -> {
                    answer = objects.getOrDefault(path, new byte[0]);
                    status = objects.containsKey(path) ? 200 : 404;
                }
            }
            status = forced != 0 ? forced : status;
            exchange.sendResponseHeaders(status, answer.length == 0 ? -1 : answer.length);
            if (answer.length > 0) {
                exchange.getResponseBody().write(answer);
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private R2CvStorage storage() {
        return new R2CvStorage(new CvStorageProperties(
                "http://127.0.0.1:" + server.getAddress().getPort(), "bucket", "id", "secret"), Clock.systemUTC());
    }

    /** Example from the Amazon S3 documentation. */
    @Test
    void signatureMatchesTheOfficialExample() {
        Map<String, String> headers = new AwsV4Signer("AKIAIOSFODNN7EXAMPLE",
                "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", "us-east-1")
                .sign("GET", "examplebucket.s3.amazonaws.com", "/test.txt", Map.of("range", "bytes=0-9"),
                        new byte[0], Instant.parse("2013-05-24T00:00:00Z"));
        assertThat(headers.get("authorization"))
                .endsWith("Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41");
    }

    @Test
    void storesReadsAndDeletes() {
        R2CvStorage storage = storage();
        storage.put("cv/a", new byte[]{1, 2, 3});
        assertThat(authorization).startsWith("AWS4-HMAC-SHA256 Credential=id/").doesNotContain("secret");
        assertThat(storage.get("cv/a")).containsExactly(1, 2, 3);
        storage.delete("cv/a");
        storage.delete("cv/a");
        assertThat(objects).isEmpty();
    }

    @Test
    void reportsErrorsAndDoesNotFollowRedirects() {
        forced = 403;
        assertThatThrownBy(() -> storage().put("cv/a", new byte[]{1})).isInstanceOf(CvStorage.StorageException.class);
        forced = 302;
        assertThatThrownBy(() -> storage().get("cv/a")).isInstanceOf(CvStorage.StorageException.class);
    }

    @Test
    void settingsAreAllOrNothingAndHideTheKeys() {
        assertThat(new CvStorageProperties("", null, " ", "").configured()).isFalse();
        assertThat(new CvStorageProperties("https://x.example", "bucket", "the-id", "the-secret").toString())
                .doesNotContain("the-id").doesNotContain("the-secret");
        assertThatThrownBy(() -> new CvStorageProperties("https://x.example", "bucket", "id", ""))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CvStorageProperties("http://x.example", "bucket", "id", "s"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CvStorageProperties("https://x.example/bucket", "bucket", "id", "s"))
                .isInstanceOf(IllegalStateException.class);
    }
}
