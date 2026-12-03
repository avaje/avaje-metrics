# avaje-metrics-jex

Provides an optional Jex HTTP filter that records request duration using avaje-metrics.

This module requires Java 21 or later and is included in the Maven reactor only on JDK 21+.
Each matched request is recorded as a `web.server.request` timer with `method`, `route`,
and `status` tags. The route tag uses Jex's matched route template, such as
`/users/{id}`. Unmatched requests do not pass through Jex filters and are not recorded.

## Maven dependency

```xml
<dependency>
  <groupId>io.avaje</groupId>
  <artifactId>avaje-metrics-jex</artifactId>
  <version>${avaje-metrics.version}</version>
</dependency>
```

The Jex dependency is provided by the application.

## Usage

```java
import io.avaje.jex.Jex;
import io.avaje.metrics.jex.JexMetricsFilter;

Jex.create()
  .filter(JexMetricsFilter.builder()
    .excludePaths("/health", "/metrics")
    .build())
  .get("/users/{id}", ctx -> ctx.text("user"))
  .port(8080)
  .start();
```

Excluded paths use `startsWith` matching. No paths are excluded by default. To use a
non-default Avaje registry, pass it to `JexMetricsFilter.builder(registry)`.

Thrown errors from the filter chain are propagated and recorded using the timer's error
statistics. The HTTP status tag is the response status visible when the filter completes.
The timer statistics are exported as count, total, and max by the current Avaje OpenTelemetry
bridges; they are not an OpenTelemetry duration histogram.
