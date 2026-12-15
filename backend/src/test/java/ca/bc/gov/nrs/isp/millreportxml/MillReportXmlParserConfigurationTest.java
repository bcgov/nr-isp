package ca.bc.gov.nrs.isp.millreportxml;

import static ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParserTest.fixture;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.util.unit.DataSize;

/** The parser the application builds from its settings, with or without the oracle profile. */
@SpringBootTest
@ActiveProfiles("test")
class MillReportXmlParserConfigurationTest {

  @Autowired private MillReportXmlProperties properties;
  @Autowired private MillReportXmlParser parser;

  @Test
  void startsWithTheConfiguredLimitAndSchemaFiles() {
    assertThat(properties.maxFileSize()).isEqualTo(DataSize.ofMegabytes(1));
    assertThat(properties.maxFileSize().toBytes()).isEqualTo(1_048_576);
    assertThat(properties.acceptBarePayload()).isTrue();
    assertThat(parser.parse(fixture("01-cls-only.xml")).isParsed()).isTrue();
    assertThat(parser.parse(fixture("09-bare-payload.xml")).isParsed()).isTrue();
  }
}
