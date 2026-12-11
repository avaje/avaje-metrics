package io.avaje.metrics.jex;

import io.avaje.jex.http.Context;
import io.avaje.jex.http.HttpFilter.FilterChain;
import io.avaje.jex.http.HttpResponseException;
import io.avaje.metrics.CollectionMode;
import io.avaje.metrics.Metrics;
import io.avaje.metrics.Timer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JexMetricsFilterTest {

  @Test
  void recordsRequestUsingMatchedRouteAndResponseStatus() {
    var registry = Metrics.createRegistry();
    var filter = JexMetricsFilter.builder(registry).build();
    var context = context("/users/42", "GET", "/users/{id}");
    var responseStatus = new AtomicInteger(200);
    when(context.status()).thenAnswer(invocation -> responseStatus.get());
    var chain = mock(FilterChain.class);
    doAnswer(invocation -> {
      responseStatus.set(201);
      return null;
    }).when(chain).proceed();

    filter.filter(context, chain);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> {
        assertThat(stats.id().name()).isEqualTo("web.server.request");
        assertThat(stats.id().tags().array())
          .containsExactly("method:GET", "route:/users/{id}", "status:201");
        assertThat(stats.count()).isEqualTo(1);
      });
  }

  @Test
  void excludedPrefixSkipsMetricsButContinuesChain() {
    var registry = Metrics.createRegistry();
    var filter = JexMetricsFilter.builder(registry)
      .excludePaths("/health", "/metrics")
      .build();
    var context = context("/health/ready", "GET", "/health/ready");
    var chain = mock(FilterChain.class);

    filter.filter(context, chain);

    assertThat(registry.collectMetrics(CollectionMode.CUMULATIVE)).isEmpty();
    org.mockito.Mockito.verify(chain).proceed();
  }

  @Test
  void usesDefaultOkStatusWhenResponseWasSentWithoutExplicitStatus() {
    var registry = Metrics.createRegistry();
    var filter = JexMetricsFilter.builder(registry).build();
    var context = context("/users", "GET", "/users");
    when(context.responseSent()).thenReturn(true);
    var chain = mock(FilterChain.class);

    filter.filter(context, chain);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> assertThat(stats.id().tags().array())
        .containsExactly("method:GET", "route:/users", "status:200"));
  }

  @Test
  void usesDefaultNoContentStatusWhenNoResponseWasSent() {
    var registry = Metrics.createRegistry();
    var filter = JexMetricsFilter.builder(registry).build();
    var context = context("/users", "GET", "/users");
    var chain = mock(FilterChain.class);

    filter.filter(context, chain);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> assertThat(stats.id().tags().array())
        .containsExactly("method:GET", "route:/users", "status:204"));
  }

  @Test
  void exceptionRecordsErrorAndPropagates() {
    var registry = Metrics.createRegistry();
    var filter = JexMetricsFilter.builder(registry).build();
    var context = context("/users/42", "GET", "/users/{id}");
    when(context.status()).thenReturn(500);
    var chain = mock(FilterChain.class);
    var error = new IllegalStateException("request failed");
    doThrow(error).when(chain).proceed();

    assertThatThrownBy(() -> filter.filter(context, chain))
      .isSameAs(error);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> {
        assertThat(stats.id().name()).isEqualTo("web.server.request.error");
        assertThat(stats.id().tags().array())
          .containsExactly("method:GET", "route:/users/{id}", "status:500");
      });
  }

  @Test
  void httpResponseExceptionUsesItsStatus() {
    var registry = Metrics.createRegistry();
    var filter = JexMetricsFilter.builder(registry).build();
    var context = context("/users/42", "GET", "/users/{id}");
    var chain = mock(FilterChain.class);
    var error = new HttpResponseException(401, "Unauthorized");
    doThrow(error).when(chain).proceed();

    assertThatThrownBy(() -> filter.filter(context, chain))
      .isSameAs(error);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> {
        assertThat(stats.id().name()).isEqualTo("web.server.request.error");
        assertThat(stats.id().tags().array())
          .containsExactly("method:GET", "route:/users/{id}", "status:401");
      });
  }

  @Test
  void emptyExcludedPrefixIsRejected() {
    assertThatThrownBy(() -> JexMetricsFilter.builder().excludePaths(""))
      .isInstanceOf(IllegalArgumentException.class);
  }

  private static List<Timer.Stats> timerStats(List<io.avaje.metrics.Metric.Statistics> statistics) {
    return statistics.stream()
      .filter(Timer.Stats.class::isInstance)
      .map(Timer.Stats.class::cast)
      .toList();
  }

  private static Context context(String path, String method, String matchedPath) {
    var context = mock(Context.class);
    when(context.path()).thenReturn(path);
    when(context.method()).thenReturn(method);
    when(context.matchedPath()).thenReturn(matchedPath);
    return context;
  }
}
