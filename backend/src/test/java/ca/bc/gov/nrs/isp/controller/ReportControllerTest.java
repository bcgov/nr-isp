package ca.bc.gov.nrs.isp.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.dto.MillTableAuditFilters;
import ca.bc.gov.nrs.isp.exception.NoReportRowsException;
import ca.bc.gov.nrs.isp.exception.ReportTimeLimitException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.reporting.GeneratedReport;
import ca.bc.gov.nrs.isp.reporting.ReportFormat;
import ca.bc.gov.nrs.isp.security.IspRoles;
import ca.bc.gov.nrs.isp.service.MillTableAuditReportService;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Request and response handling for {@code /api/reports}; SecurityConfigurationTest covers roles. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReportControllerTest {

  private static final String R10 = "/api/reports/r10-mill-table-audit";

  @Autowired private MockMvc mvc;

  @MockitoBean private MillTableAuditReportService millTableAuditReportService;

  private static JwtRequestPostProcessor approver() {
    return jwt()
        .jwt(token -> token.claim("idir_username", "JSMITH").claim("identity_provider", "idir"))
        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_APPROVER));
  }

  @ParameterizedTest
  @EnumSource(ReportFormat.class)
  void r10IsADownloadInTheFormatAskedFor(ReportFormat format) throws Exception {
    MillTableAuditFilters filters =
        new MillTableAuditFilters(
            List.of(50L, 100L), null, YearMonth.of(2024, 1), YearMonth.of(2024, 3));
    when(millTableAuditReportService.generate(filters, format, "JSMITH"))
        .thenReturn(new GeneratedReport("R10_file", format.mediaType(), new byte[] {1, 2, 3}));

    mvc.perform(
            get(R10)
                .param("format", format.name())
                .param("millIds", "50", "100")
                .param("fromAuditMonth", "2024-01")
                .param("toAuditMonth", "2024-03")
                .with(approver()))
        .andExpect(status().isOk())
        .andExpect(content().contentType(format.mediaType()))
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"R10_file\""))
        .andExpect(content().bytes(new byte[] {1, 2, 3}));
  }

  @Test
  void r10TakesZones() throws Exception {
    when(millTableAuditReportService.generate(any(), any(), any()))
        .thenReturn(
            new GeneratedReport("R10_file", ReportFormat.CSV.mediaType(), new byte[] {1}));

    mvc.perform(
            get(R10)
                .param("format", "CSV")
                .param("sellPriceZoneCodes", "01", "02")
                .param("fromAuditMonth", "2024-01")
                .param("toAuditMonth", "2024-03")
                .with(approver()))
        .andExpect(status().isOk());

    verify(millTableAuditReportService)
        .generate(
            new MillTableAuditFilters(
                null, List.of("01", "02"), YearMonth.of(2024, 1), YearMonth.of(2024, 3)),
            ReportFormat.CSV,
            "JSMITH");
  }

  static Stream<Arguments> failures() {
    return Stream.of(
        Arguments.of(new ValidationConstraintViolationException("Not these filters."), 400),
        Arguments.of(new NoReportRowsException("No rows."), 404),
        Arguments.of(new ReportTimeLimitException("Too long.", null), 504));
  }

  @ParameterizedTest
  @MethodSource("failures")
  void failuresTheUserCanActOnArePlainText(RuntimeException failure, int expectedStatus)
      throws Exception {
    when(millTableAuditReportService.generate(any(), any(), any())).thenThrow(failure);

    mvc.perform(get(R10).param("format", "PDF").with(approver()))
        .andExpect(status().is(expectedStatus))
        .andExpect(content().contentTypeCompatibleWith("text/plain"))
        .andExpect(content().string(failure.getMessage()));
  }

  @Test
  void anUnknownOrMissingFormatIsRefused() throws Exception {
    mvc.perform(get(R10).param("format", "DOCX").with(approver()))
        .andExpect(status().isBadRequest());
    mvc.perform(get(R10).with(approver())).andExpect(status().isBadRequest());
    verifyNoInteractions(millTableAuditReportService);
  }

  @Test
  void aMonthThatIsNotAMonthIsRefused() throws Exception {
    mvc.perform(
            get(R10).param("format", "PDF").param("fromAuditMonth", "2024-13").with(approver()))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(millTableAuditReportService);
  }
}
