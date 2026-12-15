package ca.bc.gov.nrs.isp.millreportxml;

import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlError.Code;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * Turns an uploaded mill report file into the report as submitted, or into the structural errors
 * that stop it from being read. In order: the size limit on the raw bytes, then one pass for
 * well-formedness, the ESF wrapper and the schema, then the read. The file's bytes are never
 * logged.
 *
 * <p>Thread-safe: the compiled schema is shared and each call builds its own parsers. The schema
 * bundle compiles when the application starts, so a missing or broken bundle stops startup rather
 * than the first upload.
 */
@Component
public class MillReportXmlParser {

  private final long maxFileSizeInBytes;
  private final MillReportXmlStructure structure;

  public MillReportXmlParser(MillReportXmlProperties properties) {
    if (properties.maxFileSize() == null) {
      throw new IllegalStateException("isp.mill-report-xml.max-file-size must be set");
    }
    this.maxFileSizeInBytes = properties.maxFileSize().toBytes();
    this.structure =
        new MillReportXmlStructure(properties.schemaFiles(), properties.acceptBarePayload());
  }

  public MillReportXmlParseResult parse(byte[] uploadedFileBytes) {
    if (uploadedFileBytes.length > maxFileSizeInBytes) {
      return MillReportXmlParseResult.rejected(
          List.of(
              new MillReportXmlError(
                  Code.FILE_TOO_LARGE,
                  null,
                  null,
                  String.format(
                      Locale.ROOT,
                      "The file is %,d bytes; a mill report file may be at most %,d bytes.",
                      uploadedFileBytes.length,
                      maxFileSizeInBytes))));
    }
    List<MillReportXmlError> structuralErrors = structure.check(uploadedFileBytes);
    if (!structuralErrors.isEmpty()) {
      return MillReportXmlParseResult.rejected(structuralErrors);
    }
    return MillReportXmlParseResult.parsed(MillReportXmlReader.read(uploadedFileBytes));
  }
}
