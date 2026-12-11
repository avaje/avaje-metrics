package io.avaje.metrics.jex;

import io.avaje.jex.http.Context;
import io.avaje.jex.http.HttpFilter;
import io.avaje.jex.http.HttpResponseException;
import io.avaje.metrics.MetricRegistry;
import io.avaje.metrics.Metrics;
import io.avaje.metrics.Tags;
import io.avaje.metrics.Timer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Records Jex request durations with method, route, and response status tags.
 */
public final class JexMetricsFilter implements HttpFilter {

  private static final String METRIC_NAME = "web.server.request";

  private final MetricRegistry registry;
  private final List<String> excludedPathPrefixes;
  private final ConcurrentMap<RequestMetricKey, Timer> timers = new ConcurrentHashMap<>();

  private JexMetricsFilter(MetricRegistry registry, List<String> excludedPathPrefixes) {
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
  public void filter(Context ctx, FilterChain chain) {
    if (isExcluded(ctx.path())) {
      chain.proceed();
      return;
    }

    long startNanos = System.nanoTime();
    Throwable error = null;
    try {
      chain.proceed();
    } catch (Throwable t) {
      error = t;
      throw t;
    } finally {
      timerFor(ctx.method(), ctx.matchedPath(), responseStatus(ctx, error)).addEventSince(error == null, startNanos);
    }
  }

  private int responseStatus(Context ctx, Throwable error) {
    if (error instanceof HttpResponseException responseException) {
      return responseException.status();
    }
    int status = ctx.status();
    if (status == 0) {
      return ctx.responseSent() ? 200 : 204;
    }
    return status;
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
   * Builder for {@link JexMetricsFilter}.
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
    public JexMetricsFilter build() {
      return new JexMetricsFilter(registry, List.copyOf(excludedPathPrefixes));
    }
  }
}
