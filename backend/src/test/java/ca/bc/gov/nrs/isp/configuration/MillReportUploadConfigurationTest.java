package ca.bc.gov.nrs.isp.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.controller.ApiExceptionHandler;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlProperties;
import io.undertow.UndertowMessages;
import jakarta.servlet.MultipartConfigElement;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.util.Collection;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletRegistrationBean;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;

/**
 * The upload limits follow the mill report file limit. MockMvc never parses multipart bodies, so
 * this checks what the servlet container is given and what the API answers when it refuses.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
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

  /** A file up to the limit is never written to disk, so storage can never fail an upload. */
  @Test
  void anAcceptedFileIsHeldInMemory() {
    assertThat(dispatcherServletRegistration.getMultipartConfig().getFileSizeThreshold())
        .isEqualTo((int) ONE_MEBIBYTE);
  }

  /** Spring tells a size refusal from any other multipart failure by the server's message. */
  @ParameterizedTest
  @MethodSource("refusalsOfOversizedUploads")
  void theServersOwnSizeRefusalsAreRecognizedAsTooLarge(IOException refusal) {
    MockHttpServletRequest oversizedUpload =
        new MockHttpServletRequest() {
          @Override
          public Collection<Part> getParts() {
            throw new IllegalStateException(refusal);
          }
        };

    assertThatThrownBy(
            () -> new StandardServletMultipartResolver().resolveMultipart(oversizedUpload))
        .isInstanceOf(MaxUploadSizeExceededException.class);
  }

  static Stream<IOException> refusalsOfOversizedUploads() {
    return Stream.of(
        UndertowMessages.MESSAGES.maxFileSizeExceeded(ONE_MEBIBYTE),
        UndertowMessages.MESSAGES.requestEntityWasTooLarge(ONE_MEBIBYTE + 65_536));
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
  void aMultipartBodyThatCannotBeReadIsABadRequestAndItsCauseIsLogged(CapturedOutput output) {
    ResponseEntity<String> response =
        apiExceptionHandler.unreadableUpload(
            new MultipartException(
                "Failed to parse multipart servlet request",
                new IOException("Connection terminated parsing multipart data")));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody())
        .isEqualTo("The upload could not be read. Choose the file and try again.");
    assertThat(output).contains("Unreadable upload: Connection terminated parsing multipart data");
  }
}
