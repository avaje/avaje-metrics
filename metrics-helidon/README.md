# avaje-metrics-helidon

Provides an optional Helidon WebServer filter that records request duration using
avaje-metrics.

This module requires Java 21 or later and is included in the Maven reactor only on JDK 21+.

Each request is recorded as a `web.server.request` timer with `method`, `route`, and
`status` tags. The route tag uses Helidon's matched route template. Unmatched requests use
the fixed value `unmatched`; raw request paths are never used as metric labels.

## Maven dependency

```xml
<dependency>
  <groupId>io.avaje</groupId>
  <artifactId>avaje-metrics-helidon</artifactId>
  <version>${avaje-metrics.version}</version>
</dependency>
```

The Helidon WebServer dependency is provided by the application.

## Usage

```java
import io.avaje.inject.Bean;
import io.avaje.inject.Factory;
import io.avaje.metrics.helidon.HelidonMetricsFilter;
import io.helidon.webserver.http.Filter;

@Factory
class MetricsConfig {

  @Bean
  Filter metricsFilter() {
    return HelidonMetricsFilter.builder()
      .excludePaths("/health", "/metrics")
      .build();
  }
}
```

Register the filter with the application's Helidon routing. For applications not using
Avaje Inject, add the returned filter to the Helidon routing configuration. To use a
non-default Avaje registry, pass it to `HelidonMetricsFilter.builder(registry)`.

Excluded paths use `startsWith` matching. No paths are excluded by default.

Thrown errors are propagated and recorded using the timer's error statistics. The HTTP
status tag is the response status visible when the filter completes. The metric's timer
statistics are exported as count, total, and max by the current Avaje OpenTelemetry bridges;
they are not an OpenTelemetry duration histogram.
