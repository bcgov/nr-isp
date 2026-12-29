package ca.bc.gov.nrs.isp.controller;

import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.MillUpdate;
import ca.bc.gov.nrs.isp.dto.NewMill;
import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.security.IspRoles;
import ca.bc.gov.nrs.isp.service.MillService;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Request and response handling for {@code /api/mills}; SecurityConfigurationTest covers roles. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MillControllerTest {

  private static final String VALID_MILL =
      """
      {"millNumber": 100, "millName": "Test Mill", "ispSellPriceZoneCode": "01",
       "clientNumber": "00012345", "clientLocnCode": "01", "effectiveDate": "2020-01-01",
       "expiryDate": "9999-12-31", "comments": "Comment"}
      """;

  private static final Mill MILL =
      new Mill(
          1, 100, "Test Mill", "01", "00012345", "01", LocalDate.of(2020, 1, 1),
          LocalDate.of(9999, 12, 31), "Comment", 1, "JSMITH",
          OffsetDateTime.of(2024, 3, 4, 10, 0, 0, 0, ZoneOffset.ofHours(-8)), "JSMITH",
          OffsetDateTime.of(2024, 3, 4, 10, 0, 0, 0, ZoneOffset.ofHours(-8)));

  private static final NewMill NEW_MILL =
      new NewMill(
          100L, "Test Mill", "01", "00012345", "01", LocalDate.of(2020, 1, 1),
          LocalDate.of(9999, 12, 31), "Comment");

  @Autowired private MockMvc mvc;

  @MockitoBean private MillService millService;

  private static JwtRequestPostProcessor admin() {
    return jwt()
        .jwt(token -> token.claim("idir_username", "JSMITH").claim("identity_provider", "idir"))
        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN));
  }

  @Test
  void listsMillsWithIsoDates() throws Exception {
    when(millService.getMills()).thenReturn(List.of(MILL));

    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].millId").value(1))
        .andExpect(jsonPath("$[0].millNumber").value(100))
        .andExpect(jsonPath("$[0].millName").value("Test Mill"))
        .andExpect(jsonPath("$[0].ispSellPriceZoneCode").value("01"))
        .andExpect(jsonPath("$[0].clientNumber").value("00012345"))
        .andExpect(jsonPath("$[0].clientLocnCode").value("01"))
        .andExpect(jsonPath("$[0].effectiveDate").value("2020-01-01"))
        .andExpect(jsonPath("$[0].expiryDate").value("9999-12-31"))
        .andExpect(jsonPath("$[0].comments").value("Comment"))
        .andExpect(jsonPath("$[0].revisionCount").value(1))
        .andExpect(jsonPath("$[0].entryUserid").value("JSMITH"))
        .andExpect(jsonPath("$[0].updateUserid").value("JSMITH"))
        .andExpect(jsonPath("$[0].updateTimestamp").value("2024-03-04T10:00:00-08:00"));
  }

  @Test
  void createsAMillAsTheSignedInUser() throws Exception {
    when(millService.createMill(NEW_MILL, "IDIR\\JSMITH")).thenReturn(MILL);

    mvc.perform(
            post("/api/mills").with(admin()).contentType(MediaType.APPLICATION_JSON).content(VALID_MILL))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.millId").value(1));
  }

  @Test
  void addsAVersionOfAnExistingMillNumber() throws Exception {
    when(millService.addMillVersion(NEW_MILL, "IDIR\\JSMITH")).thenReturn(MILL);

    mvc.perform(
            post("/api/mills/100/versions")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_MILL))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.millId").value(1));
    verify(millService, never()).createMill(any(), anyString());
  }

  @Test
  void refusesAVersionWhoseBodyNamesAnotherMillNumber() throws Exception {
    mvc.perform(
            post("/api/mills/200/versions")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_MILL))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    "The mill number in the request body (100) does not match the one in the path"
                        + " (200)."));
    verify(millService, never()).addMillVersion(any(), anyString());
  }

  @Test
  void editsTheMillVersionWithTheIdAtTheRevisionTheUserRead() throws Exception {
    MillUpdate expected =
        new MillUpdate(
            "Renamed Mill", "01", "00012345", "01", LocalDate.of(2020, 1, 1),
            LocalDate.of(2030, 6, 30), "Comment", 3);
    when(millService.updateMill(1, expected, "IDIR\\JSMITH")).thenReturn(MILL);

    mvc.perform(
            put("/api/mills/1")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"millName": "Renamed Mill", "ispSellPriceZoneCode": "01",
                     "clientNumber": "00012345", "clientLocnCode": "01",
                     "effectiveDate": "2020-01-01", "expiryDate": "2030-06-30",
                     "comments": "Comment", "revisionCount": 3}
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.millId").value(1));
  }

  @Test
  void refusesAnEditThatDoesNotSayWhichRevisionItChanges() throws Exception {
    mvc.perform(
            put("/api/mills/1")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"millName": "Renamed Mill", "ispSellPriceZoneCode": "01",
                     "clientNumber": "00012345", "clientLocnCode": "01",
                     "effectiveDate": "2020-01-01", "expiryDate": "2030-06-30",
                     "comments": "Comment"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("revisionCount: must not be null"));
    verify(millService, never()).updateMill(anyLong(), any(), anyString());
  }

  @Test
  void returnsAStaleEditAsAConflictWithItsReason() throws Exception {
    when(millService.updateMill(anyLong(), any(), anyString()))
        .thenThrow(
            new StaleRevisionException("Mill 100 was changed by BJONES after you opened it."));

    mvc.perform(
            put("/api/mills/1")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"millName": "Renamed Mill", "ispSellPriceZoneCode": "01",
                     "clientNumber": "00012345", "clientLocnCode": "01",
                     "effectiveDate": "2020-01-01", "expiryDate": "2030-06-30",
                     "comments": "Comment", "revisionCount": 1}
                    """))
        .andExpect(status().isConflict())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
        .andExpect(content().string("Mill 100 was changed by BJONES after you opened it."));
  }

  @Test
  void refusesAnApproverANewVersion() throws Exception {
    JwtRequestPostProcessor approver =
        jwt()
            .jwt(
                token ->
                    token.claim("idir_username", "APPROVER").claim("identity_provider", "idir"))
            .authorities(new SimpleGrantedAuthority(IspRoles.ISP_APPROVER));

    mvc.perform(
            post("/api/mills/100/versions")
                .with(approver)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_MILL))
        .andExpect(status().isForbidden());
    verify(millService, never()).addMillVersion(any(), anyString());
  }

  @Test
  void rejectsAnIncompleteMillWithTheFieldErrors() throws Exception {
    mvc.perform(
            post("/api/mills")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"millNumber": 100, "millName": " ", "ispSellPriceZoneCode": "01",
                     "clientNumber": "123456789", "clientLocnCode": "01",
                     "effectiveDate": "2020-01-01", "comments": "Comment"}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
        .andExpect(
            content()
                .string("clientNumber: size must be between 0 and 8; millName: must not be blank"));
    verify(millService, never()).createMill(any(), anyString());
  }

  /** A field of a mill body, a value for it as JSON, and why the API refuses that value. */
  static Stream<Arguments> refusedValues() {
    return Stream.of(
        arguments("comments", "null", "must not be blank"),
        arguments("comments", "\"\"", "must not be blank"),
        arguments("comments", "\"  \"", "must not be blank"),
        arguments("comments", "\"" + "x".repeat(4001) + "\"", "size must be between 0 and 4000"),
        arguments("ispSellPriceZoneCode", "null", "must not be blank"),
        arguments("ispSellPriceZoneCode", "\"\"", "must not be blank"),
        arguments("ispSellPriceZoneCode", "\"  \"", "must not be blank"),
        arguments("ispSellPriceZoneCode", "\"001\"", "size must be between 0 and 2"));
  }

  @ParameterizedTest
  @MethodSource("refusedValues")
  void requiresCommentsAndAZoneToAddOrEditAMill(String field, String value, String reason)
      throws Exception {
    String newMill =
        VALID_MILL.replaceFirst("\"" + field + "\": \"[^\"]*\"", "\"" + field + "\": " + value);
    String edit = newMill.replace("\"millNumber\": 100", "\"revisionCount\": 3");

    for (MockHttpServletRequestBuilder request :
        List.of(
            post("/api/mills").content(newMill),
            post("/api/mills/100/versions").content(newMill),
            put("/api/mills/1").content(edit))) {
      mvc.perform(request.with(admin()).contentType(MediaType.APPLICATION_JSON))
          .andExpect(status().isBadRequest())
          .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
          .andExpect(content().string(field + ": " + reason));
    }
    verifyNoInteractions(millService);
  }

  @Test
  void acceptsCommentsUpToTheirColumnLength() throws Exception {
    when(millService.createMill(any(), anyString())).thenReturn(MILL);

    mvc.perform(
            post("/api/mills")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_MILL.replace("\"Comment\"", "\"" + "x".repeat(4000) + "\"")))
        .andExpect(status().isCreated());
  }

  @Test
  void rejectsAnUnreadableBody() throws Exception {
    mvc.perform(
            post("/api/mills")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"millNumber\": \"not a number\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content().string("Invalid request body: the submitted data could not be parsed."));
  }

  @Test
  void returnsBusinessRuleMessagesAsPlainText() throws Exception {
    when(millService.createMill(any(), anyString()))
        .thenThrow(
            new ValidationConstraintViolationException(
                "Invalid Client Location Code: 01 for Client Number 00012345 does not exist."));

    mvc.perform(
            post("/api/mills").with(admin()).contentType(MediaType.APPLICATION_JSON).content(VALID_MILL))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    "Invalid Client Location Code: 01 for Client Number 00012345 does not exist."));
  }

  @Test
  void returnsTheDatabaseReasonWhenAConstraintRefusesTheChange() throws Exception {
    when(millService.deleteMill(1, 3, "IDIR\\JSMITH"))
        .thenThrow(
            new DataIntegrityViolationException(
                "PreparedStatementCallback; SQL [DELETE FROM MILL]",
                new SQLIntegrityConstraintViolationException(
                    "ORA-02292: integrity constraint (ISP.MR_MILL_FK) violated - child record found\n")));

    mvc.perform(delete("/api/mills/1?revisionCount=3").with(admin()))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    "ORA-02292: integrity constraint (ISP.MR_MILL_FK) violated - child record found"));
  }

  @Test
  void refusesAWriteWithoutAnIdirUsername() throws Exception {
    mvc.perform(
            post("/api/mills")
                .with(
                    jwt()
                        .jwt(token -> token.claim("identity_provider", "idir"))
                        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(VALID_MILL))
        .andExpect(status().isUnauthorized());
    verify(millService, never()).createMill(any(), anyString());
  }

  @Test
  void refusesADeleteWithoutAnIdirUsername() throws Exception {
    mvc.perform(
            delete("/api/mills/1?revisionCount=3")
                .with(
                    jwt()
                        .jwt(token -> token.claim("identity_provider", "idir"))
                        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN))))
        .andExpect(status().isUnauthorized());
    verify(millService, never()).deleteMill(anyLong(), anyInt(), anyString());
  }

  @Test
  void deletesAMill() throws Exception {
    when(millService.deleteMill(1, 3, "IDIR\\JSMITH")).thenReturn(true);

    mvc.perform(delete("/api/mills/1?revisionCount=3").with(admin())).andExpect(status().isNoContent());
  }

  @Test
  void refusesADeleteThatDoesNotSayWhichRevisionItDeletes() throws Exception {
    mvc.perform(delete("/api/mills/1").with(admin())).andExpect(status().isBadRequest());

    verify(millService, never()).deleteMill(anyLong(), anyInt(), anyString());
  }

  @Test
  void answersNotFoundForAMissingMill() throws Exception {
    when(millService.deleteMill(999, 3, "IDIR\\JSMITH")).thenReturn(false);

    mvc.perform(delete("/api/mills/999?revisionCount=3").with(admin())).andExpect(status().isNotFound());
  }

  @Test
  void exportsCsvAsAnAttachment() throws Exception {
    byte[] csv = "Mill Number\n100\n".getBytes();
    when(millService.exportMillsAsCsv()).thenReturn(csv);

    mvc.perform(get("/api/mills/export/csv").with(admin()).accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(content().contentType("text/csv"))
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"mills.csv\""))
        .andExpect(content().bytes(csv));
  }

  @Test
  void exportsPdfAsAnAttachment() throws Exception {
    byte[] pdf = "%PDF-1.4".getBytes();
    when(millService.exportMillsAsPdf()).thenReturn(pdf);

    mvc.perform(get("/api/mills/export/pdf").with(admin()))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_PDF))
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"mills.pdf\""))
        .andExpect(content().bytes(pdf));
  }
}
