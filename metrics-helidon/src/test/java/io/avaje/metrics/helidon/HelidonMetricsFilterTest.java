package io.avaje.metrics.helidon;

import io.avaje.metrics.CollectionMode;
import io.avaje.metrics.Metrics;
import io.avaje.metrics.Timer;
import io.helidon.webserver.http.FilterChain;
import io.helidon.webserver.http.RoutingRequest;
import io.helidon.webserver.http.RoutingResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HelidonMetricsFilterTest {

  @Test
  void recordsRequestUsingMatchedRouteAndStatus() {
    var registry = Metrics.createRegistry();
    var filter = HelidonMetricsFilter.builder(registry).build();
    var request = request("/customers/42", "GET", Optional.of("/customers/{id}"));
    var response = response(200);
    var chain = mock(FilterChain.class);

    filter.filter(chain, request, response);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> {
        assertThat(stats.id().name()).isEqualTo("web.server.request");
        assertThat(stats.id().tags().array())
          .containsExactly("method:GET", "route:/customers/{id}", "status:200");
        assertThat(stats.count()).isEqualTo(1);
      });
  }

  @Test
  void recordsServerErrorStatusOnNormalResponse() {
    var registry = Metrics.createRegistry();
    var filter = HelidonMetricsFilter.builder(registry).build();
    var request = request("/customers/42", "GET", Optional.of("/customers/{id}"));
    var response = response(503);
    var chain = mock(FilterChain.class);

    filter.filter(chain, request, response);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> {
        assertThat(stats.id().name()).isEqualTo("web.server.request");
        assertThat(stats.id().tags().array())
          .containsExactly("method:GET", "route:/customers/{id}", "status:503");
      });
  }

  @Test
  void excludedPrefixSkipsMetricsButContinuesChain() {
    var registry = Metrics.createRegistry();
    var filter = HelidonMetricsFilter.builder(registry)
      .excludePaths("/health", "/metrics")
      .build();
    var request = request("/health/ready", "GET", Optional.of("/health/ready"));
    var response = response(200);
    var chain = mock(FilterChain.class);

    filter.filter(chain, request, response);

    assertThat(registry.collectMetrics(CollectionMode.CUMULATIVE)).isEmpty();
    org.mockito.Mockito.verify(chain).proceed();
  }

  @Test
  void unmatchedRouteUsesFixedLabelInsteadOfRequestPath() {
    var registry = Metrics.createRegistry();
    var filter = HelidonMetricsFilter.builder(registry).build();
    var request = request("/private/one-off", "GET", Optional.empty());
    var response = response(404);
    var chain = mock(FilterChain.class);

    filter.filter(chain, request, response);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> assertThat(stats.id().tags().array())
        .containsExactly("method:GET", "route:unmatched", "status:404"));
  }

  @Test
  void exceptionRecordsErrorAndPropagates() {
    var registry = Metrics.createRegistry();
    var filter = HelidonMetricsFilter.builder(registry).build();
    var request = request("/customers/42", "GET", Optional.of("/customers/{id}"));
    var response = response(500);
    var chain = mock(FilterChain.class);
    var error = new IllegalStateException("request failed");
    doThrow(error).when(chain).proceed();

    assertThatThrownBy(() -> filter.filter(chain, request, response))
      .isSameAs(error);

    assertThat(timerStats(registry.collectMetrics(CollectionMode.CUMULATIVE)))
      .singleElement()
      .satisfies(stats -> {
        assertThat(stats.id().name()).isEqualTo("web.server.request.error");
        assertThat(stats.id().tags().array())
          .containsExactly("method:GET", "route:/customers/{id}", "status:500");
      });
  }

  @Test
  void emptyExcludedPrefixIsRejected() {
    assertThatThrownBy(() -> HelidonMetricsFilter.builder().excludePaths(""))
      .isInstanceOf(IllegalArgumentException.class);
  }

  private static List<Timer.Stats> timerStats(List<io.avaje.metrics.Metric.Statistics> statistics) {
    return statistics.stream()
      .filter(Timer.Stats.class::isInstance)
      .map(Timer.Stats.class::cast)
      .toList();
  }

  private static RoutingRequest request(String path, String method, Optional<String> route) {
    var request = mock(RoutingRequest.class, RETURNS_DEEP_STUBS);
    when(request.path().rawPath()).thenReturn(path);
    when(request.prologue().method().text()).thenReturn(method);
    when(request.matchingPattern()).thenReturn(route);
    return request;
  }

  private static RoutingResponse response(int status) {
    var response = mock(RoutingResponse.class, RETURNS_DEEP_STUBS);
    when(response.status().code()).thenReturn(status);
    return response;
  }
}
