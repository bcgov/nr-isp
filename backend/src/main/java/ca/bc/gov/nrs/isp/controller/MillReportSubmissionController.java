package ca.bc.gov.nrs.isp.controller;

import static ca.bc.gov.nrs.isp.controller.OracleServices.require;

import ca.bc.gov.nrs.isp.dto.MillReportPreview;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParser;
import ca.bc.gov.nrs.isp.security.ClientScope;
import ca.bc.gov.nrs.isp.service.MillReportPreviewService;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Mill reports that forest clients upload as XML files. For now only a preview: the file is read
 * and checked against every submission rule, and nothing is saved.
 */
@RestController
@RequestMapping("/mill-report-submissions")
public class MillReportSubmissionController {

  private final ObjectProvider<MillReportPreviewService> millReportPreviewService;
  private final ObjectProvider<MillReportXmlParser> millReportXmlParser;

  public MillReportSubmissionController(
      ObjectProvider<MillReportPreviewService> millReportPreviewService,
      ObjectProvider<MillReportXmlParser> millReportXmlParser) {
    this.millReportPreviewService = millReportPreviewService;
    this.millReportXmlParser = millReportXmlParser;
  }

  /**
   * Previews an uploaded mill report file for the signed-in submitter's forest clients.
   *
   * The answer is 200 whenever the file was looked at, including when it cannot be read or breaks
   * a rule: those are the preview's result, in the body. A missing or empty file is a 400, and so
   * is more than one, because the preview covers one report and must not drop another unsaid. The
   * user's scope is taken before the file is read, so a user without a forest-client grant gets a
   * 403 and nothing is looked up.
   *
   * The parser gets the file's original bytes, never text decoded from them, so the file's own
   * encoding declaration applies and line numbers match the file. Neither the bytes nor the
   * messages about them are logged, because they hold the client's sales.
   */
  @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public MillReportPreview previewMillReport(
      @RequestPart(name = "file", required = false) List<MultipartFile> files,
      JwtAuthenticationToken authentication)
      throws IOException {
    ClientScope clientScope = ClientScope.from(authentication.getAuthorities());
    if (files == null || files.getFirst().isEmpty()) {
      throw new ValidationConstraintViolationException(
          "Choose a mill report XML file that is not empty.");
    }
    if (files.size() > 1) {
      throw new ValidationConstraintViolationException("Upload one mill report file at a time.");
    }
    MillReportPreviewService previewService = require(millReportPreviewService);
    MillReportXmlParser parser =
        millReportXmlParser.getIfAvailable(
            () -> {
              throw new ResponseStatusException(
                  HttpStatus.SERVICE_UNAVAILABLE, "Mill report files cannot be read yet.");
            });
    return previewService.previewUploadedMillReport(
        parser.parse(files.getFirst().getBytes()), clientScope);
  }
}
