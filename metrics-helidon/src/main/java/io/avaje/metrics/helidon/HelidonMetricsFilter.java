package io.avaje.metrics.helidon;

import io.avaje.metrics.MetricRegistry;
import io.avaje.metrics.Metrics;
import io.avaje.metrics.Tags;
import io.avaje.metrics.Timer;
import io.helidon.webserver.http.Filter;
import io.helidon.webserver.http.FilterChain;
import io.helidon.webserver.http.RoutingRequest;
import io.helidon.webserver.http.RoutingResponse;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Records Helidon WebServer request durations with method, route, and response status tags.
 */
public final class HelidonMetricsFilter implements Filter {

  private static final String METRIC_NAME = "web.server.request";
  private static final String UNMATCHED_ROUTE = "unmatched";

  private final MetricRegistry registry;
  private final List<String> excludedPathPrefixes;
  private final ConcurrentMap<RequestMetricKey, Timer> timers = new ConcurrentHashMap<>();

  private HelidonMetricsFilter(MetricRegistry registry, List<String> excludedPathPrefixes) {
    this.registry = registry;
    this.excludedPathPrefixes = excludedPathPrefixes;
  }

  /**
   * Returns a builder using the default metrics registry.
   */
  public static Builder builder() {
    return new Builder(Metrics.registry());
  }

  /**
   * Returns a builder using the given metrics registry.
   */
  public static Builder builder(MetricRegistry registry) {
    return new Builder(registry);
  }

  @Override
  public void filter(FilterChain chain, RoutingRequest req, RoutingResponse res) {
    String requestPath = req.path().rawPath();
    if (isExcluded(requestPath)) {
      chain.proceed();
      return;
    }

    String method = req.prologue().method().text();
    long startNanos = System.nanoTime();
    Throwable error = null;
    try {
      chain.proceed();
    } catch (Throwable t) {
      error = t;
      throw t;
    } finally {
      String route = req.matchingPattern().orElse(UNMATCHED_ROUTE);
      int status = res.status().code();
      timerFor(method, route, status).addEventSince(error == null, startNanos);
    }
  }

  private boolean isExcluded(String requestPath) {
    for (String prefix : excludedPathPrefixes) {
      if (requestPath.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  private Timer timerFor(String method, String route, int status) {
    var key = new RequestMetricKey(method, route, status);
    return timers.computeIfAbsent(key, this::createTimer);
  }

  private Timer createTimer(RequestMetricKey key) {
    return registry.timerBuilder(METRIC_NAME)
      .tags(Tags.of(
        "method:" + key.method(),
        "route:" + key.route(),
        "status:" + key.status()))
      .build();
  }

  private record RequestMetricKey(String method, String route, int status) {
  }

  /**
   * Builder for {@link HelidonMetricsFilter}.
   */
  public static final class Builder {

    private final MetricRegistry registry;
    private final List<String> excludedPathPrefixes = new ArrayList<>();

    private Builder(MetricRegistry registry) {
      this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Adds request path prefixes to exclude from metrics.
     * Uses {@code startsWith} matching; for example, {@code "/health"} also excludes
     * {@code "/health/ready"}.
     */
    public Builder excludePaths(String... prefixes) {
      Objects.requireNonNull(prefixes, "prefixes");
      for (String prefix : prefixes) {
        addExcludedPathPrefix(prefix);
      }
      return this;
    }

    /**
     * Adds request path prefixes to exclude from metrics.
     * Uses {@code startsWith} matching.
     */
    public Builder excludePaths(Collection<String> prefixes) {
      Objects.requireNonNull(prefixes, "prefixes");
      for (String prefix : prefixes) {
        addExcludedPathPrefix(prefix);
      }
      return this;
    }

    private void addExcludedPathPrefix(String prefix) {
      Objects.requireNonNull(prefix, "prefix");
      if (prefix.isEmpty()) {
        throw new IllegalArgumentException("Excluded path prefix must not be empty");
      }
      excludedPathPrefixes.add(prefix);
    }

    /**
     * Builds the filter.
     */
    public HelidonMetricsFilter build() {
      return new HelidonMetricsFilter(registry, List.copyOf(excludedPathPrefixes));
    }
  }
}
