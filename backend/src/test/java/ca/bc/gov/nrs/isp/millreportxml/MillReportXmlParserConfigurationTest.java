package ca.bc.gov.nrs.isp.millreportxml;

import static ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParserTest.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.unit.DataSize;

/**
 * Whether the application builds the parser: never without a schema bundle, always from a bundle
 * that compiles, and never past a bundle that does not.
 */
@SpringBootTest
@ActiveProfiles("test")
class MillReportXmlParserConfigurationTest {

  @Autowired private MillReportXmlProperties properties;
  @Autowired private ObjectProvider<MillReportXmlParser> parser;

  private final ApplicationContextRunner contextRunner =
      new ApplicationContextRunner()
          .withUserConfiguration(ParserConfiguration.class)
          .withPropertyValues("isp.mill-report-xml.max-file-size=1MB");

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(MillReportXmlProperties.class)
  @Import(MillReportXmlParser.class)
  static class ParserConfiguration {}

  /** The application's own settings, which name no schema bundle. */
  @Test
  void startsWithoutTheParserWhenNoSchemaBundleIsConfigured() {
    assertThat(properties.maxFileSize()).isEqualTo(DataSize.ofMegabytes(1));
    assertThat(properties.maxFileSize().toBytes()).isEqualTo(1_048_576);
    assertThat(properties.acceptBarePayload()).isTrue();
    assertThat(properties.schemaFiles()).isNull();
    assertThat(parser.getIfAvailable()).isNull();
  }

  @Test
  void buildsTheParserFromConfiguredSchemaFiles() {
    contextRunner
        .withPropertyValues(
            "isp.mill-report-xml.schema-files="
                + String.join(",", MillReportXmlParserTest.ANY_CONTENT_SCHEMA))
        .run(
            context -> {
              assertThat(context).hasSingleBean(MillReportXmlParser.class);
              MillReportXmlParser configuredParser = context.getBean(MillReportXmlParser.class);
              assertThat(configuredParser.parse(fixture("01-cls-only.xml")).isParsed()).isTrue();
            });
  }

  @Test
  void buildsTheParserFromSchemaFilesWrittenAsAList() {
    contextRunner
        .withPropertyValues(
            "isp.mill-report-xml.schema-files[0]="
                + MillReportXmlParserTest.ANY_CONTENT_SCHEMA.get(0),
            "isp.mill-report-xml.schema-files[1]="
                + MillReportXmlParserTest.ANY_CONTENT_SCHEMA.get(1))
        .run(context -> assertThat(context).hasSingleBean(MillReportXmlParser.class));
  }

  @Test
  void stopsStartupWhenAConfiguredSchemaFileIsMissing() {
    contextRunner
        .withPropertyValues("isp.mill-report-xml.schema-files=mill-report-xml/no-such-schema.xsd")
        .run(
            context ->
                assertThat(context)
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("mill-report-xml/no-such-schema.xsd"));
  }
}
