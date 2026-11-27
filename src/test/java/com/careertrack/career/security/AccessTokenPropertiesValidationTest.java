package com.careertrack.career.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** Misconfiguration stops the service at startup, not at the first request. */
class AccessTokenPropertiesValidationTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(AccessTokenProperties.class)
    static class Config {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    "careertrack.access-token.issuer=careertrack-auth",
                    "careertrack.access-token.audience=careertrack-api"
            );

    @Test
    void startsWithAnHttpJwksUri() {
        runner.withPropertyValues("careertrack.access-token.jwk-set-uri=http://auth:8081/.well-known/jwks.json")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void failsWithoutAJwksUri() {
        runner.run(context -> assertThat(context).hasFailed());
    }

    @Test
    void failsWithANonHttpJwksUri() {
        runner.withPropertyValues("careertrack.access-token.jwk-set-uri=file:///etc/passwd")
                .run(context -> assertThat(context).hasFailed());
    }
}
