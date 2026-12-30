package ca.bc.gov.nrs.isp.configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.security.IspRoles;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * The API's request rules. {@link #passesSecurity()} accepts whatever the handler answered (404
 * for an endpoint not ported yet, 503 without Oracle, 400 for an empty body); a 401 or 403 means a
 * rule refused the request.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityConfigurationTest {

  @Autowired private MockMvc mvc;

  private static JwtRequestPostProcessor user(String... roles) {
    return jwt()
        .jwt(token -> token.claim("idir_username", "JSMITH").claim("identity_provider", "idir"))
        .authorities(
            Arrays.stream(roles)
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role))
                .toList());
  }

  private static ResultMatcher passesSecurity() {
    return result -> assertThat(result.getResponse().getStatus()).isNotIn(401, 403);
  }

  private static JwtRequestPostProcessor admin() {
    return user(IspRoles.ISP_ADMIN);
  }

  /** A Business BCeID user with one forest-client grant, as the role converter maps it. */
  private static JwtRequestPostProcessor submitter() {
    return jwt()
        .jwt(
            token ->
                token.claim("bceid_username", "CLERK1").claim("identity_provider", "bceidbusiness"))
        .authorities(
            new SimpleGrantedAuthority(IspRoles.ISP_SUBMITTER),
            new SimpleGrantedAuthority(IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + "00012345"));
  }

  /** A Business BCeID user without a grant. */
  private static JwtRequestPostProcessor industryUserWithoutRole() {
    return jwt()
        .jwt(
            token ->
                token.claim("bceid_username", "CLERK2").claim("identity_provider", "bceidbusiness"));
  }

  /**
   * Every kind of staff resource: Mills reads and exports, the zone list, internal endpoints,
   * reports, approve and reject, and a write of every method on and off Mills.
   */
  static Stream<Arguments> staffResources() {
    return Stream.of(
        Arguments.of(HttpMethod.GET, "/api/mills"),
        Arguments.of(HttpMethod.GET, "/api/mills/export/csv"),
        Arguments.of(HttpMethod.GET, "/api/mills/export/pdf"),
        Arguments.of(HttpMethod.GET, "/api/isp-sell-price-zone-codes"),
        Arguments.of(HttpMethod.GET, "/api/internal/cache"),
        Arguments.of(HttpMethod.POST, "/api/internal/cache/evict"),
        Arguments.of(HttpMethod.POST, "/api/R10"),
        Arguments.of(HttpMethod.POST, "/api/R11"),
        Arguments.of(HttpMethod.POST, "/api/R12"),
        Arguments.of(HttpMethod.POST, "/api/R13"),
        Arguments.of(HttpMethod.POST, "/api/mill-report-submissions/5000/approve"),
        Arguments.of(HttpMethod.POST, "/api/mill-report-submissions/5000/reject"),
        Arguments.of(HttpMethod.POST, "/api/mills"),
        Arguments.of(HttpMethod.PUT, "/api/mills/1"),
        Arguments.of(HttpMethod.DELETE, "/api/mills/1"),
        Arguments.of(HttpMethod.POST, "/api/sales-summary"),
        Arguments.of(HttpMethod.PUT, "/api/sales-summary/1"),
        Arguments.of(HttpMethod.PATCH, "/api/sales-summary/1"),
        Arguments.of(HttpMethod.DELETE, "/api/sales-summary/1"),
        Arguments.of(HttpMethod.GET, "/api/submissions"),
        Arguments.of(HttpMethod.GET, "/api/isp-inbox"),
        Arguments.of(HttpMethod.GET, "/api/isp-inbox/export/csv"),
        Arguments.of(HttpMethod.GET, "/api/isp-inbox/export/pdf"),
        Arguments.of(HttpMethod.GET, "/api/isp-submission-status-codes"),
        Arguments.of(HttpMethod.GET, "/api/isp-search"),
        Arguments.of(HttpMethod.GET, "/api/isp-search/export/csv"),
        Arguments.of(HttpMethod.GET, "/api/isp-search/export/pdf"),
        Arguments.of(HttpMethod.GET, "/api/mill-report-status-codes"));
  }

  /** The staff Inbox and Search and the status choices they filter by. */
  static Stream<String> staffListReads() {
    return Stream.of(
        "/api/isp-inbox?submissionStatusCode=INB",
        "/api/isp-inbox/export/csv?submissionStatusCode=INB",
        "/api/isp-inbox/export/pdf?submissionStatusCode=INB",
        "/api/isp-submission-status-codes",
        "/api/isp-search?millReportStatusCode=PRO",
        "/api/isp-search/export/csv?millReportStatusCode=PRO",
        "/api/isp-search/export/pdf?millReportStatusCode=PRO",
        "/api/mill-report-status-codes");
  }

  private static JwtRequestPostProcessor approver() {
    return user(IspRoles.ISP_APPROVER);
  }

  @Test
  void statusAndProbesArePublic() throws Exception {
    mvc.perform(get("/api/status")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
    mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
  }

  @Test
  void apiRequiresAToken() throws Exception {
    mvc.perform(get("/api/session/me")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/mills")).andExpect(status().isUnauthorized());
  }

  @Test
  void sessionDescribesTheSignedInUser() throws Exception {
    mvc.perform(get("/api/session/me").with(approver()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("JSMITH"))
        .andExpect(jsonPath("$.roles", contains(IspRoles.ISP_APPROVER)));
  }

  @Test
  void usersWithoutAnIspRoleOnlyReachTheirSession() throws Exception {
    mvc.perform(get("/api/session/me").with(user()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", empty()))
        .andExpect(jsonPath("$.clientNumbers", empty()));
    mvc.perform(get("/api/mills").with(user())).andExpect(status().isForbidden());
    mvc.perform(post("/api/R10").with(user())).andExpect(status().isForbidden());
  }

  @ParameterizedTest(name = "{0} {1}")
  @MethodSource("staffResources")
  void submittersAreDeniedEveryStaffResource(HttpMethod method, String path) throws Exception {
    mvc.perform(request(method, path).with(submitter())).andExpect(status().isForbidden());
  }

  @ParameterizedTest(name = "{0} {1}")
  @MethodSource("staffResources")
  void usersWithoutARoleAreDeniedEveryStaffResource(HttpMethod method, String path)
      throws Exception {
    mvc.perform(request(method, path).with(user())).andExpect(status().isForbidden());
    mvc.perform(request(method, path).with(industryUserWithoutRole()))
        .andExpect(status().isForbidden());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("staffListReads")
  void staffListsNeedATokenAndAStaffRole(String path) throws Exception {
    mvc.perform(get(path)).andExpect(status().isUnauthorized());
    mvc.perform(get(path).with(submitter())).andExpect(status().isForbidden());
    mvc.perform(get(path).with(approver())).andExpect(passesSecurity());
    mvc.perform(get(path).with(admin())).andExpect(passesSecurity());
  }

  @Test
  void submittersReachTheirSession() throws Exception {
    mvc.perform(get("/api/session/me").with(submitter()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.identityProvider").value("bceidbusiness"))
        .andExpect(jsonPath("$.roles", empty()))
        .andExpect(jsonPath("$.clientNumbers", contains("00012345")));
    mvc.perform(get("/api/session/me").with(industryUserWithoutRole()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles", empty()))
        .andExpect(jsonPath("$.clientNumbers", empty()));
  }

  /** Without the oracle profile the preview answers 503 once security lets the request through. */
  @Test
  void onlySubmittersMayPreviewAMillReport() throws Exception {
    String preview = "/api/mill-report-submissions/preview";
    MockMultipartFile file =
        new MockMultipartFile("file", "report.xml", "application/xml", "<x/>".getBytes());

    mvc.perform(multipart(preview).file(file).with(submitter())).andExpect(passesSecurity());

    mvc.perform(multipart(preview).file(file)).andExpect(status().isUnauthorized());
    mvc.perform(multipart(preview).file(file).with(admin())).andExpect(status().isForbidden());
    mvc.perform(multipart(preview).file(file).with(approver())).andExpect(status().isForbidden());
    mvc.perform(multipart(preview).file(file).with(user())).andExpect(status().isForbidden());
    mvc.perform(multipart(preview).file(file).with(industryUserWithoutRole()))
        .andExpect(status().isForbidden());

    // The rule opens this one method and path to submitters, and nothing around it.
    for (HttpMethod method :
        List.of(HttpMethod.GET, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)) {
      mvc.perform(request(method, preview).with(submitter())).andExpect(status().isForbidden());
    }
    for (String path : List.of("/api/mill-report-submissions", preview + "/1")) {
      mvc.perform(multipart(path).file(file).with(submitter())).andExpect(status().isForbidden());
    }
  }

  /**
   * A submitter role with no forest-client grant has no clients to report for. Provider binding
   * never issues one; if it did, the preview refuses it before reading the file.
   */
  @Test
  void aSubmitterWithoutAForestClientGrantCannotPreview() throws Exception {
    JwtRequestPostProcessor submitterWithoutClient =
        jwt()
            .jwt(
                token ->
                    token
                        .claim("bceid_username", "CLERK3")
                        .claim("identity_provider", "bceidbusiness"))
            .authorities(new SimpleGrantedAuthority(IspRoles.ISP_SUBMITTER));

    mvc.perform(
            multipart("/api/mill-report-submissions/preview")
                .file(
                    new MockMultipartFile(
                        "file", "report.xml", "application/xml", "<x/>".getBytes()))
                .with(submitterWithoutClient))
        .andExpect(status().isForbidden());
  }

  @Test
  void aWriteWhoseAuditUserIdWouldNotFitIsRefused() throws Exception {
    // IDIR\ plus 26 characters is 31 bytes, one more than the audit columns hold.
    JwtRequestPostProcessor adminWithLongUsername =
        jwt()
            .jwt(
                token ->
                    token
                        .claim("idir_username", "A".repeat(26))
                        .claim("identity_provider", "idir"))
            .authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN));

    mvc.perform(
            post("/api/mills")
                .with(adminWithLongUsername)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"millNumber": 100, "millName": "Test Mill", "ispSellPriceZoneCode": "01",
                     "clientNumber": "00012345", "clientLocnCode": "01",
                     "effectiveDate": "2020-01-01", "comments": "Comment"}
                    """))
        .andExpect(status().isForbidden());
    mvc.perform(delete("/api/mills/1?revisionCount=1").with(adminWithLongUsername))
        .andExpect(status().isForbidden());
  }

  @Test
  void approversReadAndReportButDoNotMaintain() throws Exception {
    mvc.perform(get("/api/mills").with(approver())).andExpect(passesSecurity());
    mvc.perform(post("/api/R10").with(approver())).andExpect(passesSecurity());
    mvc.perform(post("/api/R13").with(approver())).andExpect(passesSecurity());

    mvc.perform(post("/api/mills").with(approver())).andExpect(status().isForbidden());
    mvc.perform(put("/api/mills/1").with(approver())).andExpect(status().isForbidden());
    mvc.perform(patch("/api/sales-summary/other").with(approver())).andExpect(status().isForbidden());
    mvc.perform(delete("/api/mills/1?revisionCount=1").with(approver())).andExpect(status().isForbidden());
  }

  /** Without the oracle profile a decision answers 503 once security lets the request through. */
  @ParameterizedTest
  @ValueSource(strings = {"approve", "reject"})
  void onlyApproversAndAdministratorsDecideOnASubmission(String decision) throws Exception {
    String path = "/api/mill-report-submissions/5000/" + decision;
    String body =
        """
        {"revisionCount": 1, "reason": "Wrong month"}
        """;

    for (JwtRequestPostProcessor staff : List.of(approver(), admin())) {
      mvc.perform(post(path).with(staff).contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isServiceUnavailable());
    }
    mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isUnauthorized());
    for (JwtRequestPostProcessor other :
        List.of(submitter(), user(), industryUserWithoutRole())) {
      mvc.perform(post(path).with(other).contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isForbidden());
    }

    // The rule opens these two paths to approvers, and nothing around them.
    for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE)) {
      mvc.perform(request(method, path).with(approver())).andExpect(status().isForbidden());
    }
    for (String nearby : List.of("/api/mill-report-submissions/5000", path + "/1")) {
      mvc.perform(post(nearby).with(approver())).andExpect(status().isForbidden());
    }
  }

  @Test
  void administratorsMaintainReferenceData() throws Exception {
    mvc.perform(post("/api/mills").with(admin())).andExpect(passesSecurity());
    mvc.perform(put("/api/mills/1").with(admin())).andExpect(passesSecurity());
    mvc.perform(delete("/api/mills/1?revisionCount=1").with(admin())).andExpect(passesSecurity());
  }

  @Test
  void internalEndpointsAreAdministratorOnly() throws Exception {
    mvc.perform(get("/api/internal/cache").with(approver())).andExpect(status().isForbidden());
    mvc.perform(post("/api/internal/cache/evict").with(approver())).andExpect(status().isForbidden());
    mvc.perform(get("/api/internal/cache").with(admin())).andExpect(passesSecurity());
  }

  @Test
  void pathsOutsideTheApiAreDenied() throws Exception {
    mvc.perform(get("/").with(admin())).andExpect(status().isForbidden());
    mvc.perform(get("/actuator/env").with(admin())).andExpect(status().isForbidden());
  }
}
