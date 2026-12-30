package ca.bc.gov.nrs.isp.reporting;

import java.util.Locale;
import org.springframework.http.MediaType;

/** The formats a report can be downloaded in. */
public enum ReportFormat {
  PDF(MediaType.APPLICATION_PDF, true),
  CSV(MediaType.parseMediaType("text/csv"), false),
  XLSX(
      MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
      false);

  private final MediaType mediaType;
  private final boolean paged;

  ReportFormat(MediaType mediaType, boolean paged) {
    this.mediaType = mediaType;
    this.paged = paged;
  }

  public MediaType mediaType() {
    return mediaType;
  }

  /** Whether the report has pages. Without them its heading appears once, above all the rows. */
  boolean paged() {
    return paged;
  }

  public String fileExtension() {
    return name().toLowerCase(Locale.ROOT);
  }
}
