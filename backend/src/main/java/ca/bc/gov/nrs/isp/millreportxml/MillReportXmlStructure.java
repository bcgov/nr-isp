package ca.bc.gov.nrs.isp.millreportxml;

import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlError.Code;
import java.io.ByteArrayInputStream;
import java.io.CharConversionException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.Source;
import javax.xml.transform.sax.SAXSource;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import org.w3c.dom.ls.DOMImplementationLS;
import org.w3c.dom.ls.LSInput;
import org.xml.sax.Attributes;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.Locator;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.XMLFilterImpl;

/**
 * The checks a file must pass before it is read: well-formed XML with no DOCTYPE, an ESF wrapper
 * holding exactly one ISP payload (or a bare payload, when accepted), and the schema bundle. One
 * SAX pass over the uploaded bytes runs all three, so every position refers to the original file,
 * wrapper included.
 *
 * <p>The schema bundle is compiled once from the classpath. Nothing is fetched while compiling or
 * validating: imports resolve only to classpath files, external access is switched off, and a
 * compiled bundle never loads the schemas a file names in {@code xsi:schemaLocation}.
 */
final class MillReportXmlStructure {

  static final String ESF_NAMESPACE = "http://www.for.gov.bc.ca/schema/esf";
  static final String ISP_NAMESPACE = "http://www.for.gov.bc.ca/schema/isp";

  /** Enough to correct a file in one pass, while keeping the response small for a broken file. */
  static final int MAX_REPORTED_SCHEMA_ERRORS = 100;

  private static final String CLASSPATH_SCHEME = "classpath";

  /** Schema messages quote the offending value; a 4,000-character comment is not worth echoing. */
  private static final Pattern LONG_QUOTED_VALUE = Pattern.compile("'([^']{60})[^']+'");

  /** The validation rule ID that prefixes each schema message, such as {@code cvc-type.3.1.3: }. */
  private static final Pattern SCHEMA_RULE_ID = Pattern.compile("^cvc-[\\w.-]+: ");

  private final Schema schema;
  private final boolean acceptBarePayload;

  MillReportXmlStructure(List<String> schemaFiles, boolean acceptBarePayload) {
    this.schema = compileSchema(schemaFiles);
    this.acceptBarePayload = acceptBarePayload;
  }

  /** Returns every structural problem found, in file order, or an empty list. */
  List<MillReportXmlError> check(byte[] uploadedFileBytes) {
    EnvelopeObserver envelopeObserver = new EnvelopeObserver(newSecureXmlReader());
    StructureErrorCollector errorCollector = new StructureErrorCollector();
    Validator validator = newOfflineValidator(errorCollector);
    try {
      validator.validate(
          new SAXSource(
              envelopeObserver, new InputSource(new ByteArrayInputStream(uploadedFileBytes))));
    } catch (SAXException | IOException stopped) {
      // A fatal error or the error limit stopped the pass, and the collector has recorded why.
      errorCollector.recordUnexplainedStop(stopped);
    }
    return errorCollector.errors(envelopeObserver.envelopeErrors());
  }

  /** Records the root and the payload elements as they pass on to the validator. */
  private final class EnvelopeObserver extends XMLFilterImpl {

    private Locator locator;
    private int elementDepth;
    private ObservedElement rootElement;
    private ObservedElement submissionContentElement;
    private boolean insideSubmissionContent;
    private boolean reachedEndOfRoot;

    /** The payload and the first extra element beside it, which is enough to refuse the file. */
    private final List<ObservedElement> payloadElements = new ArrayList<>(2);

    EnvelopeObserver(XMLReader parser) {
      super(parser);
    }

    @Override
    public void setDocumentLocator(Locator locator) {
      this.locator = locator;
      super.setDocumentLocator(locator);
    }

    @Override
    public void startElement(String uri, String localName, String qName, Attributes attributes)
        throws SAXException {
      elementDepth++;
      ObservedElement element =
          new ObservedElement(
              uri, localName, qName, locator.getLineNumber(), locator.getColumnNumber());
      if (elementDepth == 1) {
        rootElement = element;
      } else if (elementDepth == 2 && element.is(ESF_NAMESPACE, "submissionContent")) {
        submissionContentElement = element;
        insideSubmissionContent = true;
      } else if (elementDepth == 3 && insideSubmissionContent && payloadElements.size() < 2) {
        payloadElements.add(element);
      }
      super.startElement(uri, localName, qName, attributes);
    }

    @Override
    public void endElement(String uri, String localName, String qName) throws SAXException {
      if (elementDepth == 2) {
        insideSubmissionContent = false;
      } else if (elementDepth == 1) {
        reachedEndOfRoot = true;
      }
      elementDepth--;
      super.endElement(uri, localName, qName);
    }

    /**
     * Applies the wrapper rules in code, so they hold whatever the schema bundle's wildcard allows.
     * The schema alone would also accept any global ISP element, such as {@code
     * isp:ISPMillReport}, as the root or as the payload.
     */
    List<MillReportXmlError> envelopeErrors() {
      if (rootElement == null) {
        return List.of();
      }
      if (rootElement.is(ISP_NAMESPACE, "ISPSubmission")) {
        return acceptBarePayload
            ? List.of()
            : List.of(
                rootElement.error(
                    Code.BARE_PAYLOAD_NOT_ACCEPTED,
                    "The file must wrap isp:ISPSubmission in esf:ESFSubmission."));
      }
      if (!rootElement.is(ESF_NAMESPACE, "ESFSubmission")) {
        String acceptedRoots =
            acceptBarePayload ? "esf:ESFSubmission or isp:ISPSubmission" : "esf:ESFSubmission";
        return List.of(
            rootElement.error(
                Code.UNSUPPORTED_ROOT_ELEMENT,
                "The file must start with %s; found %s."
                    .formatted(acceptedRoots, rootElement.describe())));
      }
      if (payloadElements.isEmpty()) {
        if (!reachedEndOfRoot) {
          // Checking stopped early, so the payload may still follow.
          return List.of();
        }
        ObservedElement where =
            submissionContentElement == null ? rootElement : submissionContentElement;
        return List.of(
            where.error(
                Code.MISSING_PAYLOAD,
                "esf:submissionContent must hold one isp:ISPSubmission; found none."));
      }
      List<MillReportXmlError> errors = new ArrayList<>();
      ObservedElement payload = payloadElements.getFirst();
      if (!payload.is(ISP_NAMESPACE, "ISPSubmission")) {
        errors.add(
            payload.error(
                Code.UNSUPPORTED_PAYLOAD,
                "esf:submissionContent must hold isp:ISPSubmission in namespace %s; found %s."
                    .formatted(ISP_NAMESPACE, payload.describe())));
      }
      for (ObservedElement extraPayload : payloadElements.subList(1, payloadElements.size())) {
        errors.add(
            extraPayload.error(
                Code.MULTIPLE_PAYLOADS,
                "esf:submissionContent must hold exactly one element; found another, %s."
                    .formatted(extraPayload.describe())));
      }
      return errors;
    }
  }

  private record ObservedElement(
      String namespace, String localName, String qualifiedName, int line, int column) {

    boolean is(String expectedNamespace, String expectedLocalName) {
      return expectedNamespace.equals(namespace) && expectedLocalName.equals(localName);
    }

    /** Names the element as written, with its namespace: a wrong namespace is the usual fault. */
    String describe() {
      return namespace.isEmpty()
          ? "'%s' with no namespace".formatted(qualifiedName)
          : "'%s' in namespace %s".formatted(qualifiedName, namespace);
    }

    MillReportXmlError error(Code code, String message) {
      return new MillReportXmlError(code, positionOrNull(line), positionOrNull(column), message);
    }
  }

  /**
   * Keeps the first fatal error and the schema errors. The validator reports one bad value twice at
   * the same position (the facet it breaks, then the element it makes invalid); those become one
   * error. Only pairs are joined: one start tag can have thousands of invalid attributes, all at
   * the same position, and joining them all would get past the error limit.
   */
  private static final class StructureErrorCollector implements ErrorHandler {

    private MillReportXmlError notWellFormedError;
    private final List<MillReportXmlError> schemaErrors = new ArrayList<>();
    private boolean lastErrorIsAPair;
    private boolean stoppedAtErrorLimit;

    @Override
    public void warning(SAXParseException exception) throws SAXException {
      // The bundle has nothing a valid file should only be warned about; refuse rather than guess.
      error(exception);
    }

    @Override
    public void error(SAXParseException exception) throws SAXException {
      Integer line = positionOrNull(exception.getLineNumber());
      Integer column = positionOrNull(exception.getColumnNumber());
      String message = readableSchemaMessage(exception.getMessage());
      if (!schemaErrors.isEmpty() && !lastErrorIsAPair) {
        MillReportXmlError previous = schemaErrors.getLast();
        if (line != null
            && line.equals(previous.xmlLineNumber())
            && column != null
            && column.equals(previous.xmlColumnNumber())) {
          schemaErrors.set(
              schemaErrors.size() - 1,
              new MillReportXmlError(
                  Code.SCHEMA_VIOLATION, line, column, previous.message() + " " + message));
          lastErrorIsAPair = true;
          return;
        }
      }
      if (schemaErrors.size() == MAX_REPORTED_SCHEMA_ERRORS) {
        stoppedAtErrorLimit = true;
        throw new SAXException("Stopped after " + MAX_REPORTED_SCHEMA_ERRORS + " schema errors");
      }
      schemaErrors.add(new MillReportXmlError(Code.SCHEMA_VIOLATION, line, column, message));
      lastErrorIsAPair = false;
    }

    @Override
    public void fatalError(SAXParseException exception) throws SAXException {
      String message =
          isCausedByUndecodableBytes(exception)
              ? ("The file has bytes that are not valid in its character encoding (%s). A file"
                      + " whose XML declaration names no encoding must be UTF-8.")
                  .formatted(exception.getMessage())
              : exception.getMessage();
      notWellFormedError =
          new MillReportXmlError(
              Code.NOT_WELL_FORMED,
              positionOrNull(exception.getLineNumber()),
              positionOrNull(exception.getColumnNumber()),
              message);
      throw exception;
    }

    private static boolean isCausedByUndecodableBytes(Throwable exception) {
      for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
        if (cause instanceof CharConversionException) {
          return true;
        }
      }
      return false;
    }

    /** Fails closed if the pass stopped without saying why. */
    void recordUnexplainedStop(Exception exception) {
      if (notWellFormedError == null && !stoppedAtErrorLimit) {
        notWellFormedError =
            new MillReportXmlError(Code.NOT_WELL_FORMED, null, null, exception.getMessage());
      }
    }

    /**
     * A file that is not well-formed reports only that. Wrapper errors come next and replace the
     * schema errors, which would only describe the wrong payload.
     */
    List<MillReportXmlError> errors(List<MillReportXmlError> envelopeErrors) {
      if (notWellFormedError != null) {
        return List.of(notWellFormedError);
      }
      if (!envelopeErrors.isEmpty()) {
        return envelopeErrors;
      }
      if (stoppedAtErrorLimit) {
        List<MillReportXmlError> limitedErrors = new ArrayList<>(schemaErrors);
        limitedErrors.add(
            new MillReportXmlError(
                Code.TOO_MANY_ERRORS,
                null,
                null,
                "Checking stopped after %d errors. Correct these and upload the file again."
                    .formatted(MAX_REPORTED_SCHEMA_ERRORS)));
        return limitedErrors;
      }
      return List.copyOf(schemaErrors);
    }
  }

  /**
   * Drops the validation rule ID, writes ISP and ESF element names with their usual prefixes
   * instead of the full namespace, and shortens long quoted values.
   */
  static String readableSchemaMessage(String parserMessage) {
    String message = SCHEMA_RULE_ID.matcher(parserMessage).replaceFirst("");
    message =
        message
            .replace("\"" + ISP_NAMESPACE + "\":", "isp:")
            .replace("\"" + ESF_NAMESPACE + "\":", "esf:");
    return LONG_QUOTED_VALUE.matcher(message).replaceAll("'$1...'");
  }

  private static Integer positionOrNull(int position) {
    return position > 0 ? position : null;
  }

  private Validator newOfflineValidator(ErrorHandler errorHandler) {
    Validator validator = schema.newValidator();
    try {
      validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
    } catch (SAXException unsupported) {
      throw new IllegalStateException(
          "The XML validator cannot be restricted to offline use", unsupported);
    }
    validator.setErrorHandler(errorHandler);
    return validator;
  }

  /** A namespace-aware SAX parser that refuses a DOCTYPE, so no DTD or entity is ever processed. */
  private static XMLReader newSecureXmlReader() {
    try {
      SAXParserFactory factory = SAXParserFactory.newDefaultNSInstance();
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      factory.setXIncludeAware(false);
      return factory.newSAXParser().getXMLReader();
    } catch (ParserConfigurationException | SAXException unsupported) {
      throw new IllegalStateException("The XML parser cannot be secured", unsupported);
    }
  }

  private static Schema compileSchema(List<String> schemaFiles) {
    if (schemaFiles == null || schemaFiles.isEmpty()) {
      throw new IllegalStateException(
          "isp.mill-report-xml.schema-files must list the schema files to validate against");
    }
    SchemaFactory factory = SchemaFactory.newDefaultInstance();
    try {
      factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
      factory.setErrorHandler(FAIL_ON_ANY_SCHEMA_PROBLEM);
      factory.setResourceResolver(MillReportXmlStructure::resolveImportOnClasspath);
      Source[] sources =
          schemaFiles.stream()
              .map(schemaFile -> URI.create(CLASSPATH_SCHEME + ":/" + schemaFile))
              .map(location -> new StreamSource(openOnClasspath(location), location.toString()))
              .toArray(Source[]::new);
      return factory.newSchema(sources);
    } catch (SAXException invalidBundle) {
      throw new IllegalStateException(
          "The mill report XML schema files do not compile: " + schemaFiles, invalidBundle);
    }
  }

  /**
   * A failed import is only a warning to the schema factory, and would leave the bundle's types
   * undefined; treat every problem as fatal so a broken bundle stops startup.
   */
  private static final ErrorHandler FAIL_ON_ANY_SCHEMA_PROBLEM =
      new ErrorHandler() {
        @Override
        public void warning(SAXParseException exception) throws SAXException {
          throw exception;
        }

        @Override
        public void error(SAXParseException exception) throws SAXException {
          throw exception;
        }

        @Override
        public void fatalError(SAXParseException exception) throws SAXException {
          throw exception;
        }
      };

  /**
   * Resolves {@code xs:import} and {@code xs:include} locations against the importing file's
   * classpath location. An absolute URL would mean fetching at startup, so it is refused.
   */
  private static LSInput resolveImportOnClasspath(
      String type, String namespaceUri, String publicId, String systemId, String baseUri) {
    if (systemId == null) {
      return null;
    }
    URI location = URI.create(baseUri).resolve(systemId);
    if (!CLASSPATH_SCHEME.equals(location.getScheme())) {
      throw new IllegalStateException(
          "Schema location %s in %s must be a path relative to the importing file"
              .formatted(systemId, baseUri));
    }
    LSInput input = newLsInput();
    input.setSystemId(location.toString());
    input.setByteStream(openOnClasspath(location));
    return input;
  }

  private static InputStream openOnClasspath(URI classpathLocation) {
    String resourcePath = classpathLocation.getPath().substring(1);
    InputStream stream =
        MillReportXmlStructure.class.getClassLoader().getResourceAsStream(resourcePath);
    if (stream == null) {
      throw new IllegalStateException("Schema file " + resourcePath + " is not on the classpath");
    }
    return stream;
  }

  private static LSInput newLsInput() {
    try {
      DOMImplementationLS domImplementation =
          (DOMImplementationLS)
              DocumentBuilderFactory.newDefaultInstance()
                  .newDocumentBuilder()
                  .getDOMImplementation();
      return domImplementation.createLSInput();
    } catch (ParserConfigurationException unsupported) {
      throw new IllegalStateException("Cannot create a schema input", unsupported);
    }
  }
}
