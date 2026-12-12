package com.smartparking.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitingServiceTest {

    private RateLimitingService service;

    @BeforeEach
    void setUp() {
        service = new RateLimitingService();
        ReflectionTestUtils.setField(service, "lockRequestsPerMinute", 1000);
        ReflectionTestUtils.setField(service, "bookRequestsPerMinute", 1000);
        ReflectionTestUtils.setField(service, "viewRequestsPerMinute", 1000);
        ReflectionTestUtils.setField(service, "receiptRequestsPerMinute", 1000);
        ReflectionTestUtils.setField(service, "generalRequestsPerMinute", 1000);
        ReflectionTestUtils.setField(service, "authRequestsPerMinute", 3);
        ReflectionTestUtils.setField(service, "bucketTtlMs", 3600000L);
    }

    @Test
    void shouldAllowUpToAuthThreshold_ThenBlock() {
        String ip = "192.168.1.10";

        assertThat(service.isAuthAllowed(ip)).isTrue();
        assertThat(service.isAuthAllowed(ip)).isTrue();
        assertThat(service.isAuthAllowed(ip)).isTrue();
        // 4th attempt exceeds the 3/minute capacity
        assertThat(service.isAuthAllowed(ip)).isFalse();
    }

    @Test
    void shouldTrackAuthBucketIndependentlyPerIp() {
        assertThat(service.isAuthAllowed("10.0.0.1")).isTrue();
        assertThat(service.isAuthAllowed("10.0.0.1")).isTrue();
        assertThat(service.isAuthAllowed("10.0.0.1")).isTrue();
        assertThat(service.isAuthAllowed("10.0.0.1")).isFalse();

        // A different client IP has its own bucket
        assertThat(service.isAuthAllowed("10.0.0.2")).isTrue();
    }

    @Test
    void shouldNotAffectGeneralBucket_WhenAuthExhausted() {
        String ip = "192.168.1.20";
        for (int i = 0; i < 5; i++) {
            service.isAuthAllowed(ip);
        }
        assertThat(service.isAuthAllowed(ip)).isFalse();

        // General endpoints still allowed - login limiting must not starve the app
        assertThat(service.isGeneralAllowed(ip)).isTrue();
        assertThat(service.isViewAllowed(ip)).isTrue();
    }

    @Test
    void shouldNotConsumeAuthTokens_ForGeneralRequests() {
        String ip = "192.168.1.30";
        for (int i = 0; i < 50; i++) {
            service.isGeneralAllowed(ip);
        }
        // Auth bucket untouched by general traffic
        assertThat(service.isAuthAllowed(ip)).isTrue();
        assertThat(service.isAuthAllowed(ip)).isTrue();
        assertThat(service.isAuthAllowed(ip)).isTrue();
    }

    @Test
    void shouldReportTimeToNextToken_ForAuthBucket() {
        String ip = "192.168.1.40";
        for (int i = 0; i < 3; i++) {
            service.isAuthAllowed(ip);
        }
        service.isAuthAllowed(ip); // exhaust
        long wait = service.getTimeToNextToken(ip, "AUTH");
        assertThat(wait).isGreaterThan(0);
    }
}
