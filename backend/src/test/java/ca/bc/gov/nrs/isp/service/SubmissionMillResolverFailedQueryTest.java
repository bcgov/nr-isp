package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.security.ClientScope;
import ca.bc.gov.nrs.isp.security.IspRoles;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * A query that fails reaches the caller as the same exception, so a database fault can never be
 * read as "no mill in effect", "not available" or "not approved".
 */
@ExtendWith(MockitoExtension.class)
class SubmissionMillResolverFailedQueryTest {

  private static final YearMonth OCTOBER_2026 = YearMonth.of(2026, 10);
  private static final ClientScope SUBMITTER =
      ClientScope.from(
          List.of(
              new SimpleGrantedAuthority(IspRoles.ISP_SUBMITTER),
              new SimpleGrantedAuthority(IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + "00012345")));
  private static final Mill VERSION_IN_EFFECT =
      new Mill(
          100,
          4200,
          "Mill 100",
          "01",
          "00012345",
          "01",
          LocalDate.of(2020, 1, 1),
          LocalDate.of(9999, 12, 31),
          null,
          3,
          "IDIR\\STAFF",
          null,
          "IDIR\\STAFF",
          null);

  private final DataAccessResourceFailureException outage =
      new DataAccessResourceFailureException("Database unavailable");

  @Mock private MillRepository millRepository;

  private SubmissionMillResolver resolver;

  @BeforeEach
  void setUp() {
    resolver = new SubmissionMillResolver(millRepository);
  }

  @Test
  void aFailedSearchForVersionsInEffectPropagates() {
    when(millRepository.findVersionsInEffectOn(4200, LocalDate.of(2026, 10, 31))).thenThrow(outage);

    assertThatThrownBy(() -> resolver.resolveMillForReportMonth(4200, OCTOBER_2026, SUBMITTER))
        .isSameAs(outage);
  }

  @Test
  void aFailedSearchForOtherVersionsReportsPropagates() {
    when(millRepository.findVersionsInEffectOn(eq(4200L), any()))
        .thenReturn(List.of(VERSION_IN_EFFECT));
    when(millRepository.findClientNumbersOfOtherVersionsWithReportForMonth(4200, 100, OCTOBER_2026))
        .thenThrow(outage);

    assertThatThrownBy(() -> resolver.resolveMillForReportMonth(4200, OCTOBER_2026, SUBMITTER))
        .isSameAs(outage);
  }

  @Test
  void aFailedFiledReportLookupCannotBeTreatedAsAnEmptyMonth() {
    when(millRepository.findVersionsInEffectOn(eq(4200L), any()))
        .thenReturn(List.of(VERSION_IN_EFFECT));
    when(millRepository.findReportsOfMillForMonth(100, OCTOBER_2026)).thenThrow(outage);

    assertThatThrownBy(() -> resolver.resolveMillForReportMonth(4200, OCTOBER_2026, SUBMITTER))
        .isSameAs(outage);
  }

  @Test
  void aFailedApprovalCheckPropagates() {
    when(millRepository.findVersionsInEffectOn(eq(4200L), any()))
        .thenReturn(List.of(VERSION_IN_EFFECT));
    when(millRepository.findClientNumbersOfOtherVersionsWithReportForMonth(
            eq(4200L), anyLong(), any()))
        .thenReturn(List.of());
    when(millRepository.hasApprovedReportForMonth(100, OCTOBER_2026)).thenThrow(outage);

    assertThatThrownBy(() -> resolver.resolveMillForReportMonth(4200, OCTOBER_2026, SUBMITTER))
        .isSameAs(outage);
  }
}
