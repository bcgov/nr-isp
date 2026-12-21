package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.millreportvalidation.MillForReportMonth;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NoneInEffect;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NotAvailableToAccount;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.Resolved;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.SeveralInEffect;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessResourceFailureException;

class SubmissionMillHeaderFactsTest {

  private static final YearMonth OCTOBER_2026 = YearMonth.of(2026, 10);
  private static final LocalDate LAST_DAY_OF_OCTOBER_2026 = LocalDate.of(2026, 10, 31);

  private static Resolved resolved(boolean approved, boolean anotherVersionHasReport) {
    return new Resolved(
        50,
        4200,
        "Synthetic Mill",
        "00012345",
        "01",
        "Z1",
        3,
        OCTOBER_2026,
        approved,
        anotherVersionHasReport,
        List.of());
  }

  static Stream<Arguments> answers() {
    return Stream.of(
        Arguments.of(resolved(false, false), new MillForReportMonth.InEffect(50, false)),
        Arguments.of(resolved(false, true), new MillForReportMonth.InEffect(50, true)),
        Arguments.of(new NoneInEffect(), new MillForReportMonth.NoneInEffect()),
        Arguments.of(new SeveralInEffect(), new MillForReportMonth.SeveralInEffect()),
        Arguments.of(
            new NotAvailableToAccount(), new MillForReportMonth.NotAvailableToSubmitter()));
  }

  @ParameterizedTest
  @MethodSource("answers")
  void givesTheHeaderRulesTheResolversAnswerAndKeepsIt(
      SubmissionMillResolution resolution, MillForReportMonth expected) {
    List<String> lookups = new ArrayList<>();
    SubmissionMillHeaderFacts facts =
        new SubmissionMillHeaderFacts(
            (millNumber, reportMonth) -> {
              lookups.add(millNumber + " " + reportMonth);
              return resolution;
            });

    assertThat(facts.findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026)).isEqualTo(expected);
    assertThat(lookups).containsExactly("4200 2026-10");
    assertThat(facts.resolution()).contains(resolution);
  }

  @Test
  void hasNoResolutionUntilAsked() {
    assertThat(
            new SubmissionMillHeaderFacts((millNumber, month) -> resolved(false, false))
                .resolution())
        .isEmpty();
  }

  @Test
  void answersApprovalOnlyForTheMillAndMonthItResolved() {
    SubmissionMillHeaderFacts facts =
        new SubmissionMillHeaderFacts((millNumber, month) -> resolved(true, false));

    assertThatThrownBy(() -> facts.isReportMonthApproved(50, OCTOBER_2026))
        .isInstanceOf(IllegalStateException.class);

    facts.findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026);
    assertThat(facts.isReportMonthApproved(50, OCTOBER_2026)).isTrue();
    assertThatThrownBy(() -> facts.isReportMonthApproved(51, OCTOBER_2026))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> facts.isReportMonthApproved(50, YearMonth.of(2026, 9)))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void answersNoApprovalWhenTheMillDidNotResolve() {
    SubmissionMillHeaderFacts facts =
        new SubmissionMillHeaderFacts((millNumber, month) -> new NotAvailableToAccount());
    facts.findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026);

    assertThatThrownBy(() -> facts.isReportMonthApproved(50, OCTOBER_2026))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void resolvesOnlyForTheLastDayOfAMonthAndOnlyOnce() {
    SubmissionMillHeaderFacts facts =
        new SubmissionMillHeaderFacts((millNumber, month) -> resolved(false, false));

    assertThatThrownBy(() -> facts.findMillForReportMonth(4200, LocalDate.of(2026, 10, 30)))
        .isInstanceOf(IllegalArgumentException.class);
    facts.findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026);
    assertThatThrownBy(() -> facts.findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aFailedLookupPropagatesAndAMissingAnswerIsASystemFailure() {
    DataAccessResourceFailureException databaseUnavailable =
        new DataAccessResourceFailureException("database unavailable");

    assertThatThrownBy(
            () ->
                new SubmissionMillHeaderFacts(
                        (millNumber, month) -> {
                          throw databaseUnavailable;
                        })
                    .findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026))
        .isSameAs(databaseUnavailable);
    assertThatThrownBy(
            () ->
                new SubmissionMillHeaderFacts((millNumber, month) -> null)
                    .findMillForReportMonth(4200, LAST_DAY_OF_OCTOBER_2026))
        .isInstanceOf(NullPointerException.class);
  }
}
