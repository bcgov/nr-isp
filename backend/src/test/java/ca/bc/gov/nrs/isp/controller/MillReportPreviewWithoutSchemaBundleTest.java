package ca.bc.gov.nrs.isp.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.security.IspRoles;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * With the database but no schema bundle, mill report files cannot be read, so the preview answers
 * 503 rather than reading a file it cannot validate.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:mill-report-preview-no-schema;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-schema.sql"
    })
@AutoConfigureMockMvc
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
class MillReportPreviewWithoutSchemaBundleTest {

  @Autowired private MockMvc mvc;

  @Test
  void thePreviewIsUnavailable() throws Exception {
    mvc.perform(
            multipart("/api/mill-report-submissions/preview")
                .file(
                    new MockMultipartFile(
                        "file", "report.xml", "application/xml", "<x/>".getBytes()))
                .with(
                    jwt()
                        .authorities(
                            new SimpleGrantedAuthority(IspRoles.ISP_SUBMITTER),
                            new SimpleGrantedAuthority(
                                IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + "00012345"))))
        .andExpect(status().isServiceUnavailable());
  }
}
