package ca.bc.gov.nrs.isp.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.controller.ApiExceptionHandler;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import jakarta.servlet.MultipartConfigElement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletRegistrationBean;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/**
 * The upload limits follow the mill report file limit. MockMvc never parses multipart bodies, so
 * this checks what the servlet container is given and what the API answers when it refuses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MillReportUploadConfigurationTest {

  private static final long ONE_MEBIBYTE = 1_048_576;

  @Autowired private DispatcherServletRegistrationBean dispatcherServletRegistration;
  @Autowired private ApiExceptionHandler apiExceptionHandler;

  @Test
  void theServerStopsReadingAnUploadAtTheMillReportFileLimit() {
    MultipartConfigElement multipartConfig = dispatcherServletRegistration.getMultipartConfig();

    assertThat(multipartConfig.getMaxFileSize()).isEqualTo(ONE_MEBIBYTE);
    assertThat(multipartConfig.getMaxRequestSize()).isEqualTo(ONE_MEBIBYTE + 65_536);
  }

  @Test
  void refusesToStartWithoutAFileLimit() {
    assertThatThrownBy(
            () ->
                new MillReportUploadConfiguration()
                    .multipartConfigElement(new MillReportXmlProperties(null, true, null)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("isp.mill-report-xml.max-file-size");
  }

  @Test
  void anUploadOverTheLimitGetsAPlainTextMessageNamingTheLimit() {
    ResponseEntity<String> response =
        apiExceptionHandler.uploadTooLarge(new MaxUploadSizeExceededException(ONE_MEBIBYTE));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.TEXT_PLAIN);
    assertThat(response.getBody())
        .isEqualTo("The file is too large; a mill report file may be at most 1,048,576 bytes.");
  }

  @Test
  void aMultipartBodyThatCannotBeReadIsABadRequest() {
    ResponseEntity<String> response =
        apiExceptionHandler.unreadableUpload(new MultipartException("Stream ended unexpectedly"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody())
        .isEqualTo("The upload could not be read. Choose the file and try again.");
  }
}
