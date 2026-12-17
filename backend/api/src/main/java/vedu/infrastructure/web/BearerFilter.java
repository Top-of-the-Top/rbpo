package vedu.infrastructure.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import vedu.auth.application.ports.RateLimiter;
import vedu.auth.application.services.SessionService;
import vedu.auth.application.errors.RateLimitedException;

final class BearerFilter extends OncePerRequestFilter {
  private static final long MAX_BODY = 256 * 1024;
  private final SessionService sessions;
  private final RateLimiter limits;
  private final byte[] workerKey;
  private final boolean requireTls;

  BearerFilter(SessionService sessions, RateLimiter limits, byte[] workerKey, boolean requireTls) {
    if (workerKey.length < 32) throw new IllegalArgumentException("Invalid worker key length");
    this.sessions = sessions;
    this.limits = limits;
    this.workerKey = workerKey.clone();
    this.requireTls = requireTls;
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    String path = request.getRequestURI();
    boolean internal = path.startsWith("/internal/mail/");
    if (requireTls && !request.isSecure()) {
      error(response, 403, "HTTPS_REQUIRED");
      return;
    }
    if (request.getContentLengthLong() > MAX_BODY || request.getHeader("Transfer-Encoding") != null) {
      error(response, 413, "PAYLOAD_TOO_LARGE");
      return;
    }
    try {
      if (internal) {
        String key = singleHeader(request, "X-Worker-Key");
        if (key == null || !MessageDigest.isEqual(workerKey, key.getBytes(StandardCharsets.UTF_8))) {
          error(response, 401, "UNAUTHORIZED");
          return;
        }
        authenticate("worker", "ROLE_WORKER", null);
      } else if (WebSecurity.PUBLIC.contains(path)) {
        String ip = request.getHeader("X-Real-IP");
        limits.acquire("ip", ip == null ? request.getRemoteAddr() : ip, 120, Duration.ofMinutes(1));
      } else {
        String header = singleHeader(request, "Authorization");
        if (header != null && header.startsWith("Bearer ") && header.length() <= 2048) {
          sessions.authenticate(header.substring(7)).ifPresent(claims -> {
            String id = claims.userId().toString();
            limits.acquire("user", id, 300, Duration.ofMinutes(1));
            authenticate(id, "ROLE_USER", claims.details());
          });
        }
      }
    } catch (RateLimitedException _) {
      error(response, 429, "RATE_LIMITED");
      return;
    } catch (DataAccessException _) {
      error(response, 503, "UNAVAILABLE");
      return;
    }
    chain.doFilter(request, response);
  }

  private static String singleHeader(HttpServletRequest request, String name) {
    var values = request.getHeaders(name);
    if (!values.hasMoreElements()) return null;
    var first = values.nextElement();
    return values.hasMoreElements() ? null : first;
  }

  private static void authenticate(String subject, String role, Object details) {
    var token = new UsernamePasswordAuthenticationToken(subject, null, List.of(new SimpleGrantedAuthority(role)));
    token.setDetails(details);
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(token);
    SecurityContextHolder.setContext(context);
  }

  static void error(HttpServletResponse response, int status, String code) throws IOException {
    response.setStatus(status);
    response.setContentType("application/json");
    response.getWriter().write("{\"code\":\"" + code + "\"}");
  }
}
