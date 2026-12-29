package ca.bc.gov.nrs.isp.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.security.IspRoles;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The Inbox and Search from query string to SQL, on the oracle profile's wiring against H2 in
 * Oracle mode, with the synthetic rows in db/isp-submission-lists-data.sql.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:submission-lists-e2e;MODE=Oracle;"
          + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-submission-lists-schema.sql",
      "spring.sql.init.data-locations=classpath:db/isp-submission-lists-data.sql"
    })
@AutoConfigureMockMvc
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
class SubmissionListsEndToEndTest {

  @Autowired private MockMvc mvc;

  private static JwtRequestPostProcessor approver() {
    return jwt()
        .jwt(token -> token.claim("idir_username", "JSMITH").claim("identity_provider", "idir"))
        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_APPROVER));
  }

  @Test
  void theInboxReturnsAPageOfSubmissionsWithTheirNumbersSourceAndFlags() throws Exception {
    mvc.perform(
            get("/api/isp-inbox")
                .param("submissionStatusCode", "INB")
                .param("sellPriceZoneCodes", "01")
                .param("fromReportMonth", "2024-03")
                .with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.totalPages").value(1))
        .andExpect(jsonPath("$.page").value(0))
        .andExpect(jsonPath("$.size").value(100))
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].millReportSubmissionId").value(5000))
        .andExpect(jsonPath("$.content[0].millReportId").value(1000))
        .andExpect(jsonPath("$.content[0].submissionId").value(777001))
        .andExpect(jsonPath("$.content[0].submissionSource").value("ESF"))
        .andExpect(jsonPath("$.content[0].submissionStatusCode").value("INB"))
        .andExpect(jsonPath("$.content[0].revisionCount").value(3))
        .andExpect(jsonPath("$.content[0].reportMonth").value("2024-03"))
        .andExpect(jsonPath("$.content[0].millNumber").value(1001))
        .andExpect(jsonPath("$.content[0].millName").value("Alpha Sawmill"))
        .andExpect(jsonPath("$.content[0].ispSellPriceZoneCode").value("01"))
        .andExpect(jsonPath("$.content[0].contactName").value("Pat Example"))
        .andExpect(jsonPath("$.content[0].contactPhoneNumber").value("2505550100"))
        .andExpect(jsonPath("$.content[0].flagMessages", hasSize(5)));
  }

  @Test
  void aDetachedRejectionHasNoReportMonthOrMill() throws Exception {
    mvc.perform(
            get("/api/isp-inbox")
                .param("submissionStatusCode", "REJ")
                .param("submissionId", "777004")
                .with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].millReportSubmissionId").value(5200))
        .andExpect(jsonPath("$.content[0].millReportId").value(nullValue()))
        .andExpect(jsonPath("$.content[0].reportMonth").value(nullValue()))
        .andExpect(jsonPath("$.content[0].millNumber").value(nullValue()))
        .andExpect(jsonPath("$.content[0].flagMessages", empty()));
  }

  @Test
  void searchPagesAndSortsReportsAcrossSeveralMills() throws Exception {
    mvc.perform(
            get("/api/isp-search")
                .param("millIds", "50", "150")
                .param("toReportMonth", "2024-12")
                .param("page", "1")
                .param("size", "2")
                .param("sort", "millNumber,asc")
                .with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(jsonPath("$.totalPages").value(2))
        .andExpect(jsonPath("$.content[*].millReportSubmissionId", contains(5000)))
        .andExpect(jsonPath("$.content[0].millReportStatusCode").value("PRO"))
        .andExpect(jsonPath("$.content[0].millReportUpdateUserid").value("IDIR\\CLERKA"));

    mvc.perform(get("/api/isp-search").param("millReportStatusCode", "APP").with(approver()))
        .andExpect(jsonPath("$.content[0].submissionId").value(nullValue()))
        .andExpect(jsonPath("$.content[0].submissionSource").value("STAFF_ENTRY"));
  }

  @Test
  void anEmptyResultIsAnEmptyPage() throws Exception {
    mvc.perform(get("/api/isp-search").param("millReportStatusCode", "DFT").with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()))
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.totalPages").value(0));
  }

  @Test
  void unknownSortFieldsAreRefusedEvenIfThereAreNoMatchingRows() throws Exception {
    mvc.perform(
            get("/api/isp-search")
                .param("millReportStatusCode", "DFT")
                .param("sort", "submissionStatusCode")
                .with(approver()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("This list cannot be sorted by submissionStatusCode."));
    mvc.perform(
            get("/api/isp-inbox")
                .param("submissionStatusCode", "LOB")
                .param("sort", "millReportStatusCode")
                .with(approver()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("This list cannot be sorted by millReportStatusCode."));
  }

  @Test
  void rejectedFiltersAreA400WithAMessageThePageCanShow() throws Exception {
    mvc.perform(get("/api/isp-inbox").with(approver()))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith("text/plain"))
        .andExpect(content().string(startsWith("Choose at least one filter")));
    mvc.perform(
            get("/api/isp-search")
                .param("millReportStatusCode", "PRO")
                .param("sort", "UPDATE_USERID")
                .with(approver()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("This list cannot be sorted by UPDATE_USERID."));
  }

  @Test
  void exportsAreAttachmentsOfEveryMatchingRow() throws Exception {
    mvc.perform(
            get("/api/isp-inbox/export/csv").param("submissionStatusCode", "INB").with(approver()))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith("text/csv"))
        .andExpect(
            header().string("Content-Disposition", "attachment; filename=\"isp-inbox.csv\""))
        .andExpect(content().string(startsWith("\"Submission Number\"")));
    mvc.perform(
            get("/api/isp-search/export/pdf")
                .param("millReportStatusCode", "PRO")
                .with(approver()))
        .andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf"))
        .andExpect(
            header().string("Content-Disposition", "attachment; filename=\"isp-search.pdf\""));
  }

  @Test
  void eachListOffersItsOwnStatusCodes() throws Exception {
    mvc.perform(get("/api/isp-submission-status-codes").with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].code", contains("COM", "INB", "LOB", "REJ")))
        .andExpect(jsonPath("$[1].description").value("Inbox"));
    mvc.perform(get("/api/mill-report-status-codes").with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].code", contains("APP", "DFT", "PRO", "UAP")));
  }
}
