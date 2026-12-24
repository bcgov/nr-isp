package ca.bc.gov.nrs.isp.configuration;

import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import jakarta.servlet.MultipartConfigElement;
import org.springframework.boot.web.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

/**
 * Bounds uploads by the mill report file limit, {@code isp.mill-report-xml.max-file-size}, so the
 * server refuses a larger file before reading all of it, and the limit is set in one place. This
 * replaces the {@code spring.servlet.multipart.*} settings.
 *
 * An accepted file is held in memory and never written to disk. It is parsed from memory anyway,
 * it holds a client's sales, and with nothing to store, a multipart failure always lies in the
 * request and not in the server.
 */
@Configuration
public class MillReportUploadConfiguration {

  /**
   * Room in a request for the multipart boundaries and part headers around the file. The proxy's
   * request limit in {@code frontend/coraza.conf} is the file limit plus this.
   */
  static final DataSize MULTIPART_FRAMING_ALLOWANCE = DataSize.ofKilobytes(64);

  @Bean
  public MultipartConfigElement multipartConfigElement(MillReportXmlProperties properties) {
    DataSize maxFileSize = properties.maxFileSize();
    if (maxFileSize == null) {
      throw new IllegalStateException("isp.mill-report-xml.max-file-size must be set");
    }
    MultipartConfigFactory factory = new MultipartConfigFactory();
    factory.setMaxFileSize(maxFileSize);
    factory.setFileSizeThreshold(maxFileSize);
    factory.setMaxRequestSize(
        DataSize.ofBytes(maxFileSize.toBytes() + MULTIPART_FRAMING_ALLOWANCE.toBytes()));
    return factory.createMultipartConfig();
  }
}
