package ca.bc.gov.nrs.isp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.security.IspRoles;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The oracle profile's wiring, from controller to SQL, against H2 in Oracle mode: the pattern
 * each ported page follows.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:mills-e2e;MODE=Oracle;DB_CLOSE_DELAY=-1",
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
class MillsEndToEndTest {

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void startEmpty() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    jdbcTemplate.update("DELETE FROM THE.MILL_AUDIT");
    jdbcTemplate.update("DELETE FROM THE.MILL");
    jdbcTemplate.update("DELETE FROM CLIENT_LOCATION");
  }

  private static JwtRequestPostProcessor admin() {
    return jwt()
        .jwt(token -> token.claim("idir_username", "JSMITH").claim("identity_provider", "idir"))
        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN));
  }

  private static String mill(String millName) {
    return """
        {"millNumber": 4200, "millName": "%s", "clientNumber": "00012345",
         "clientLocnCode": "01", "effectiveDate": "2020-01-01", "comments": "Ported"}
        """
        .formatted(millName);
  }

  /** The audit actions recorded by the application for the mill, oldest first. */
  private List<String> auditActions(long millId) {
    return jdbcTemplate.queryForList(
        "SELECT AUDIT_ACTION FROM THE.MILL_AUDIT WHERE MILL_ID = ? ORDER BY MILL_AUDIT_ID",
        String.class,
        millId);
  }

  private static long millId(MvcResult result) throws Exception {
    return ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.millId"))
        .longValue();
  }

  @Test
  void createsUpdatesListsAndDeletesAMill() throws Exception {
    jdbcTemplate.update("INSERT INTO CLIENT_LOCATION VALUES ('00012345', '01')");

    MvcResult created =
        mvc.perform(
                post("/api/mills")
                    .with(admin())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mill("Ported Mill")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.expiryDate").value("9999-12-31"))
            .andExpect(jsonPath("$.revisionCount").value(1))
            .andExpect(jsonPath("$.entryUserid").value("IDIR\\JSMITH"))
            .andReturn();
    long millId = millId(created);

    mvc.perform(
            post("/api/mills")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mill("Renamed Mill")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.revisionCount").value(2));

    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].millName").value("Renamed Mill"))
        .andExpect(jsonPath("$[0].updateUserid").value("IDIR\\JSMITH"));

    // In Oracle the MILL_B_I_U trigger adds the INSERT and UPDATE rows; the application adds
    // only the DELETE row.
    assertThat(auditActions(millId)).isEmpty();
    mvc.perform(delete("/api/mills/" + millId).with(admin())).andExpect(status().isNoContent());
    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").isEmpty());
    assertThat(auditActions(millId)).containsExactly("DELETE");
  }

  @Test
  void keepsAMillThatHasReportsAndRecordsNoDeletion() throws Exception {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL VALUES (7, 4200, 'Reported Mill', NULL, '00012345', '01', "
            + "DATE '2020-01-01', DATE '9999-12-31', NULL, 1, 'SYSTEM', CURRENT_TIMESTAMP, "
            + "'SYSTEM', CURRENT_TIMESTAMP)");
    jdbcTemplate.update("INSERT INTO THE.MILL_REPORT VALUES (1, 7)");

    mvc.perform(delete("/api/mills/7").with(admin()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("MREP_MILL_FK")));

    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(jsonPath("$[0].millId").value(7));
    assertThat(auditActions(7)).isEmpty();
  }
}
