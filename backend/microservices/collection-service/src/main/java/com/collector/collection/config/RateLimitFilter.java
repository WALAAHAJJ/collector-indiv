package com.collector.collection.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limite le nombre de requêtes par client et par minute (fenêtre fixe) pour freiner les abus :
 * essais répétés, aspiration du catalogue, requêtes en rafale. Au-delà du plafond, le service répond
 * 429 avec l'en-tête Retry-After. Un plafond de 0 désactive la limite.
 * Le client est identifié par l'adresse transmise par le reverse proxy (X-Forwarded-For), sinon par
 * l'adresse de la connexion. Les contrôles de santé ne sont jamais limités.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MILLIS = 60_000L;

    private final int maxRequestsPerMinute;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(
            @Value("${collector.rate-limit.requests-per-minute:600}") int maxRequestsPerMinute,
            Clock clock
    ) {
        this.maxRequestsPerMinute = maxRequestsPerMinute;
        this.clock = clock;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return maxRequestsPerMinute <= 0 || request.getRequestURI().startsWith("/actuator");
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain
    ) throws ServletException, IOException {
        long now = clock.millis();
        purgeExpired(now);
        Window window = windows.compute(clientKey(request), (key, current) ->
                current == null || now - current.start >= WINDOW_MILLIS
                        ? new Window(now, 1)
                        : new Window(current.start, current.count + 1));
        if (window.count > maxRequestsPerMinute) {
            long retryAfter = Math.max(1, (window.start + WINDOW_MILLIS - now + 999) / 1000);
            response.setStatus(429);
            response.setHeader("Retry-After", String.valueOf(retryAfter));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"Trop de requêtes, réessayez dans quelques instants.\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String clientKey(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /** Évite que la table grossisse : les fenêtres expirées sont supprimées de temps en temps. */
    private void purgeExpired(long now) {
        if (windows.size() > 10_000) {
            windows.values().removeIf(window -> now - window.start >= WINDOW_MILLIS);
        }
    }

    private record Window(long start, int count) {
    }
}
