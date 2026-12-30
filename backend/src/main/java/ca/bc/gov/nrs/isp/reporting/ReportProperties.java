package ca.bc.gov.nrs.isp.reporting;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for generating reports.
 *
 * @param timeLimit how long a report may spend on its procedure and rows together. The names for
 *     its heading, two waits for a pooled connection and writing the file come on top. All of it
 *     must stay below the Route's request timeout, so the user gets the API's explanation and not
 *     the router's error page.
 */
@ConfigurationProperties("isp.reports")
public record ReportProperties(Duration timeLimit) {}
