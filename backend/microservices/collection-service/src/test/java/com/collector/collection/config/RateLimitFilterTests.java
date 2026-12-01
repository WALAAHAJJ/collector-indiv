package com.collector.collection.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTests {

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-01-01T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static MockHttpServletResponse call(RateLimitFilter filter, String uri, String client) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRequestURI(uri);
        request.setRemoteAddr(client);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void refusesRequestsAboveTheLimitWithRetryAfter() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(3, new MutableClock());

        for (int i = 0; i < 3; i++) {
            assertThat(call(filter, "/api/categories", "10.0.0.1").getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse refused = call(filter, "/api/categories", "10.0.0.1");

        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isNotNull();
        assertThat(refused.getContentAsString()).contains("Trop de requêtes");
    }

    @Test
    void countsEachClientSeparately() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1, new MutableClock());

        assertThat(call(filter, "/api/categories", "10.0.0.1").getStatus()).isEqualTo(200);
        assertThat(call(filter, "/api/categories", "10.0.0.2").getStatus()).isEqualTo(200);
        assertThat(call(filter, "/api/categories", "10.0.0.1").getStatus()).isEqualTo(429);
    }

    @Test
    void allowsRequestsAgainOnceTheWindowHasPassed() throws Exception {
        MutableClock clock = new MutableClock();
        RateLimitFilter filter = new RateLimitFilter(1, clock);

        call(filter, "/api/categories", "10.0.0.1");
        assertThat(call(filter, "/api/categories", "10.0.0.1").getStatus()).isEqualTo(429);

        clock.advance(Duration.ofSeconds(61));

        assertThat(call(filter, "/api/categories", "10.0.0.1").getStatus()).isEqualTo(200);
    }

    @Test
    void usesTheAddressForwardedByTheProxy() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1, new MutableClock());
        MockHttpServletRequest first = new MockHttpServletRequest("GET", "/api/categories");
        first.setRequestURI("/api/categories");
        first.setRemoteAddr("172.18.0.2");
        first.addHeader("X-Forwarded-For", "203.0.113.7, 172.18.0.2");
        filter.doFilter(first, new MockHttpServletResponse(), new MockFilterChain());

        MockHttpServletRequest second = new MockHttpServletRequest("GET", "/api/categories");
        second.setRequestURI("/api/categories");
        second.setRemoteAddr("172.18.0.2");
        second.addHeader("X-Forwarded-For", "198.51.100.9");
        MockHttpServletResponse other = new MockHttpServletResponse();
        filter.doFilter(second, other, new MockFilterChain());

        assertThat(other.getStatus()).isEqualTo(200);
    }

    @Test
    void neverLimitsHealthChecks() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(1, new MutableClock());

        for (int i = 0; i < 5; i++) {
            assertThat(call(filter, "/actuator/health", "10.0.0.1").getStatus()).isEqualTo(200);
        }
    }

    @Test
    void zeroDisablesTheLimit() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(0, new MutableClock());

        for (int i = 0; i < 20; i++) {
            assertThat(call(filter, "/api/categories", "10.0.0.1").getStatus()).isEqualTo(200);
        }
    }
}
