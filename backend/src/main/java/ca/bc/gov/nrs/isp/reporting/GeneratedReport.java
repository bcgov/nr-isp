package ca.bc.gov.nrs.isp.reporting;

import org.springframework.http.MediaType;

/** A report ready to download. */
public record GeneratedReport(String fileName, MediaType mediaType, byte[] content) {}
