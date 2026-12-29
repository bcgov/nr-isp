package ca.bc.gov.nrs.isp.reporting;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for generating reports.
 *
 * @param timeLimit how long a report may take to read its rows, and how long it waits for any one
 *     answer from the database. Twice this must stay below the Route's request timeout, so the
 *     user gets the API's explanation and not the router's error page.
 */
@ConfigurationProperties("isp.reports")
public record ReportProperties(Duration timeLimit) {}
