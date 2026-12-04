package com.careertrack.career.cv;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Private bucket (Cloudflare R2, S3-compatible). All empty = the CV feature
 * is off; partly filled is a mistake and stops the start.
 */
@ConfigurationProperties("careertrack.cv.storage")
public record CvStorageProperties(String endpoint, String bucket, String accessKeyId, String secretAccessKey) {

    public CvStorageProperties {
        endpoint = clean(endpoint);
        bucket = clean(bucket);
        accessKeyId = clean(accessKeyId);
        secretAccessKey = clean(secretAccessKey);
        long filled = Stream.of(endpoint, bucket, accessKeyId, secretAccessKey).filter(s -> !s.isEmpty()).count();
        if (filled != 0 && filled != 4) {
            throw new IllegalStateException("CV storage needs all of R2_ENDPOINT, R2_BUCKET, "
                    + "R2_ACCESS_KEY_ID and R2_SECRET_ACCESS_KEY, or none of them");
        }
        if (filled == 4) {
            URI uri = URI.create(endpoint);
            boolean local = "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost());
            if (uri.getHost() == null || !("https".equals(uri.getScheme()) || local)
                    || !(uri.getPath() == null || uri.getPath().isEmpty())
                    || uri.getQuery() != null || uri.getUserInfo() != null) {
                throw new IllegalStateException("R2_ENDPOINT must look like https://host, without a path");
            }
            if (!bucket.equals(bucket.toLowerCase(Locale.ROOT)) || !bucket.matches("[a-z0-9-]{3,63}")) {
                throw new IllegalStateException("R2_BUCKET is not a valid bucket name");
            }
        }
    }

    public boolean configured() {
        return !endpoint.isEmpty();
    }

    /** Never prints the keys. */
    @Override
    public String toString() {
        return "CvStorageProperties[bucket=" + bucket + ", configured=" + configured() + "]";
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
