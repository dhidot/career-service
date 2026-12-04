package com.careertrack.career.cv;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

/** Every call is exactly one request: no retries, so usage stays predictable. */
@Component
public class R2CvStorage implements CvStorage {

    /** Below the gateway's 10 s limit. */
    private static final Duration TIMEOUT = Duration.ofSeconds(7);

    private final CvStorageProperties properties;
    private final Clock clock;
    private final AwsV4Signer signer;
    private final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    public R2CvStorage(CvStorageProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.signer = new AwsV4Signer(properties.accessKeyId(), properties.secretAccessKey(), "auto");
    }

    @Override
    public boolean available() {
        return properties.configured();
    }

    @Override
    public void put(String key, byte[] content) {
        send("PUT", key, content, 200);
    }

    @Override
    public byte[] get(String key) {
        return send("GET", key, new byte[0], 200);
    }

    @Override
    public void delete(String key) {
        send("DELETE", key, new byte[0], 204);
    }

    private byte[] send(String method, String key, byte[] body, int expected) {
        if (!available()) {
            throw new StorageException("CV storage is not configured", null);
        }
        // Keys are made by CvService: letters, digits, '-' and '/', so no encoding is needed.
        String path = "/" + properties.bucket() + "/" + key;
        URI uri = URI.create(properties.endpoint() + path);
        Map<String, String> headers = "PUT".equals(method) ? Map.of("content-type", "application/pdf") : Map.of();

        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(TIMEOUT)
                .method(method, body.length == 0
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        signer.sign(method, uri.getAuthority(), path, headers, body, clock.instant()).forEach(request::header);

        try {
            HttpResponse<byte[]> response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
            boolean gone = "DELETE".equals(method) && response.statusCode() == 404;
            if (response.statusCode() != expected && !gone) {
                throw new StorageException("CV storage answered " + response.statusCode() + " to " + method, null);
            }
            return response.body();
        } catch (IOException e) {
            throw new StorageException("CV storage is unreachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StorageException("CV storage call was interrupted", e);
        }
    }
}
