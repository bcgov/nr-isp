package ca.bc.gov.nrs.isp.millreportxml;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Settings for reading uploaded mill report XML files.
 *
 * @param maxFileSize largest file accepted, checked on the raw bytes before any parsing. Every
 *     layer in front of the API (proxy request limit, multipart limit, page check) must allow at
 *     least this much, so a client meets one limit with one message.
 * @param acceptBarePayload whether a file may hold {@code isp:ISPSubmission} on its own, without
 *     the {@code esf:ESFSubmission} wrapper
 * @param schemaFiles classpath locations of the schema files to validate against, one entry file
 *     per namespace (the ESF wrapper and the ISP payload), comma-separated in configuration.
 *     Imports inside them must be relative paths; they resolve next to the importing file on the
 *     classpath. Replacing the bundle means adding its files to the classpath and listing them
 *     here. Without this setting the application starts without {@link MillReportXmlParser}.
 */
@ConfigurationProperties("isp.mill-report-xml")
public record MillReportXmlProperties(
    DataSize maxFileSize, boolean acceptBarePayload, List<String> schemaFiles) {}
