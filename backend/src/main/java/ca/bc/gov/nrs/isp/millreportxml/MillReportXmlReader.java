package ca.bc.gov.nrs.isp.millreportxml;

import static ca.bc.gov.nrs.isp.millreportxml.MillReportXmlStructure.ESF_NAMESPACE;
import static ca.bc.gov.nrs.isp.millreportxml.MillReportXmlStructure.ISP_NAMESPACE;
import static javax.xml.stream.XMLStreamConstants.END_ELEMENT;
import static javax.xml.stream.XMLStreamConstants.START_ELEMENT;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Builds the report model from a file that passed {@link MillReportXmlStructure}. The schema has
 * fixed every element's place, count and type, so an element this reader does not know means the
 * schema bundle and the reader disagree. That is a server fault, raised as {@link
 * IllegalStateException}, never a silent drop of submitted data.
 */
final class MillReportXmlReader {

  private MillReportXmlReader() {}

  static SubmittedMillReport read(byte[] checkedFileBytes) {
    XMLStreamReader reader = null;
    try {
      reader =
          newSecureXmlInputFactory()
              .createXMLStreamReader(new ByteArrayInputStream(checkedFileBytes));
      moveToIspSubmission(reader);
      return readIspSubmission(reader);
    } catch (XMLStreamException unreadable) {
      throw new IllegalStateException(
          "A file that passed the structure check could not be read", unreadable);
    } finally {
      close(reader);
    }
  }

  /**
   * The payload is the root, or the one child of {@code esf:submissionContent}: the element the
   * structure check looked at. An {@code isp:ISPSubmission} anywhere else in the wrapper is not it.
   */
  private static void moveToIspSubmission(XMLStreamReader reader) throws XMLStreamException {
    reader.nextTag();
    if (isIspElement(reader, "ISPSubmission")) {
      return;
    }
    while (reader.nextTag() == START_ELEMENT) {
      if (!ESF_NAMESPACE.equals(reader.getNamespaceURI())
          || !"submissionContent".equals(reader.getLocalName())) {
        skipElement(reader);
      } else if (reader.nextTag() == START_ELEMENT) {
        requireIspElement(reader, "ISPSubmission");
        return;
      }
    }
    throw new IllegalStateException(
        "A file that passed the structure check has no isp:ISPSubmission");
  }

  /** Moves from a start tag to its end tag, whatever is between them. */
  private static void skipElement(XMLStreamReader reader) throws XMLStreamException {
    for (int openElements = 1; openElements > 0; ) {
      int event = reader.next();
      if (event == START_ELEMENT) {
        openElements++;
      } else if (event == END_ELEMENT) {
        openElements--;
      }
    }
  }

  /** {@code isp:ISPSubmission} holds {@code isp:ISPMillReport}, then {@code isp:ISPSubmitter}. */
  private static SubmittedMillReport readIspSubmission(XMLStreamReader reader)
      throws XMLStreamException {
    reader.nextTag();
    requireIspElement(reader, "ISPMillReport");
    int millReportXmlLineNumber = currentLineNumber(reader);
    Map<String, String> reportTexts = new HashMap<>();
    List<SubmittedLumberLine> lumberLines = new ArrayList<>();
    List<SubmittedChipLine> chipLines = new ArrayList<>();
    while (reader.nextTag() == START_ELEMENT) {
      requireIspNamespace(reader);
      switch (reader.getLocalName()) {
        case "ISPLumberDetail" -> lumberLines.add(readLumberLine(reader));
        case "ISPChipDetail" -> chipLines.add(readChipLine(reader));
        default -> putOnce(reportTexts, reader.getLocalName(), reader.getElementText());
      }
    }
    reader.nextTag();
    requireIspElement(reader, "ISPSubmitter");
    SubmittedMillReportSubmitter submitter = readSubmitter(reader);
    if (reader.nextTag() == START_ELEMENT) {
      throw new IllegalStateException(
          "The schema accepted {%s}%s after isp:ISPSubmitter"
              .formatted(reader.getNamespaceURI(), reader.getLocalName()));
    }

    SubmittedMillReport report =
        new SubmittedMillReport(
            millReportXmlLineNumber,
            requiredInteger(reportTexts.remove("reportYear"), "reportYear"),
            requiredInteger(reportTexts.remove("reportMonth"), "reportMonth"),
            reportTexts.remove("reportComment"),
            lumberLines,
            chipLines,
            submitter);
    requireAllRead(reportTexts, "isp:ISPMillReport");
    return report;
  }

  private static SubmittedMillReportSubmitter readSubmitter(XMLStreamReader reader)
      throws XMLStreamException {
    int submitterXmlLineNumber = currentLineNumber(reader);
    Map<String, String> texts = readChildTexts(reader);
    SubmittedMillReportSubmitter submitter =
        new SubmittedMillReportSubmitter(
            submitterXmlLineNumber,
            requiredInteger(texts.remove("millNumber"), "millNumber"),
            texts.remove("contactName"),
            texts.remove("contactEmail"),
            texts.remove("contactPhone"),
            contactPhoneExtensionDigits(texts.remove("contactPhoneExtension")));
    requireAllRead(texts, "isp:ISPSubmitter");
    return submitter;
  }

  private static SubmittedLumberLine readLumberLine(XMLStreamReader reader)
      throws XMLStreamException {
    int xmlLineNumber = currentLineNumber(reader);
    Map<String, String> texts = readChildTexts(reader);
    SubmittedLumberLine lumberLine =
        new SubmittedLumberLine(
            xmlLineNumber,
            texts.remove("species"),
            texts.remove("lumberGrade"),
            texts.remove("gradeDescription"),
            texts.remove("size"),
            texts.remove("finishType"),
            decimalOrNull(texts.remove("thickness")),
            decimalOrNull(texts.remove("width")),
            integerOrNull(texts.remove("length")),
            texts.remove("thickWidthUom"),
            texts.remove("volumeUnitOfMeasure"),
            decimalOrNull(texts.remove("volume")),
            decimalOrNull(texts.remove("amount")),
            texts.remove("invoiceNumber"));
    requireAllRead(texts, "isp:ISPLumberDetail");
    return lumberLine;
  }

  private static SubmittedChipLine readChipLine(XMLStreamReader reader) throws XMLStreamException {
    int xmlLineNumber = currentLineNumber(reader);
    Map<String, String> texts = readChildTexts(reader);
    SubmittedChipLine chipLine =
        new SubmittedChipLine(
            xmlLineNumber,
            texts.remove("species"),
            texts.remove("rollupSpecies"),
            texts.remove("unitOfMeasure"),
            texts.remove("wholeLogInd"),
            texts.remove("destinationCode"),
            texts.remove("destinationDescription"),
            decimalOrNull(texts.remove("volume")),
            decimalOrNull(texts.remove("amount")),
            texts.remove("invoiceNumber"));
    requireAllRead(texts, "isp:ISPChipDetail");
    return chipLine;
  }

  /**
   * Reads the text-only children of the current element by local name, leaving the reader on its
   * end tag. Text is kept exactly as written: the schema preserves whitespace in ISP strings.
   */
  private static Map<String, String> readChildTexts(XMLStreamReader reader)
      throws XMLStreamException {
    Map<String, String> texts = new HashMap<>();
    while (reader.nextTag() == START_ELEMENT) {
      requireIspNamespace(reader);
      putOnce(texts, reader.getLocalName(), reader.getElementText());
    }
    return texts;
  }

  private static void putOnce(Map<String, String> texts, String elementName, String text) {
    if (texts.put(elementName, text) != null) {
      throw new IllegalStateException("The schema accepted a repeated isp:" + elementName);
    }
  }

  private static void requireAllRead(Map<String, String> unreadTexts, String parentElementName) {
    if (!unreadTexts.isEmpty()) {
      throw new IllegalStateException(
          "The schema accepted elements in %s that this reader does not read: %s"
              .formatted(parentElementName, unreadTexts.keySet()));
    }
  }

  private static void requireIspElement(XMLStreamReader reader, String expectedLocalName) {
    if (!isIspElement(reader, expectedLocalName)) {
      throw new IllegalStateException(
          "The schema accepted {%s}%s where this reader expects isp:%s"
              .formatted(reader.getNamespaceURI(), reader.getLocalName(), expectedLocalName));
    }
  }

  private static void requireIspNamespace(XMLStreamReader reader) {
    if (!ISP_NAMESPACE.equals(reader.getNamespaceURI())) {
      throw new IllegalStateException(
          "The schema accepted {%s}%s inside the ISP payload"
              .formatted(reader.getNamespaceURI(), reader.getLocalName()));
    }
  }

  private static boolean isIspElement(XMLStreamReader reader, String localName) {
    return ISP_NAMESPACE.equals(reader.getNamespaceURI())
        && localName.equals(reader.getLocalName());
  }

  /** The line where the current start tag ends, which is its only line for one-line tags. */
  private static int currentLineNumber(XMLStreamReader reader) {
    return reader.getLocation().getLineNumber();
  }

  /**
   * Schema integers and decimals collapse surrounding whitespace, so the trimmed text is the value.
   */
  private static int requiredInteger(String text, String elementName) {
    if (text == null) {
      throw new IllegalStateException("The schema accepted a file without isp:" + elementName);
    }
    return Integer.parseInt(text.trim());
  }

  private static Integer integerOrNull(String text) {
    return text == null ? null : Integer.valueOf(text.trim());
  }

  /**
   * The schema accepts a nonnegative integer, including a plus sign and signed zero. Only the
   * digits are dialled, and leading zeros matter.
   */
  private static String contactPhoneExtensionDigits(String text) {
    if (text == null) {
      return null;
    }
    String extension = text.trim();
    return extension.startsWith("+") || extension.matches("-0+")
        ? extension.substring(1)
        : extension;
  }

  private static BigDecimal decimalOrNull(String text) {
    return text == null ? null : new BigDecimal(text.trim());
  }

  /** Same protections as the structure check, which has already refused any DOCTYPE. */
  private static XMLInputFactory newSecureXmlInputFactory() {
    XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
    return factory;
  }

  private static void close(XMLStreamReader reader) {
    if (reader == null) {
      return;
    }
    try {
      reader.close();
    } catch (XMLStreamException ignored) {
      // Closing a reader over a byte array releases nothing that could fail.
    }
  }
}
