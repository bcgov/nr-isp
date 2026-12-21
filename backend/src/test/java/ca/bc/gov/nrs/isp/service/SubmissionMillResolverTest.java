package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.exception.StaleRevisionException;
import ca.bc.gov.nrs.isp.security.ClientScope;
import ca.bc.gov.nrs.isp.security.IspRoles;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NoneInEffect;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.NotAvailableToAccount;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.Resolved;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.SeveralInEffect;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Mill resolution through the oracle profile's wiring and real SQL, on H2 in Oracle mode. H2 keeps
 * a time of day in {@code DATE} columns here, as Oracle does.
 *
 * The nested classes share this class's application context and database, so it is not marked
 * dirty: each nested class would otherwise start a context against the database the previous one
 * left open.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:submission-mill;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-schema.sql"
    })
@ActiveProfiles({"test", "oracle"})
class SubmissionMillResolverTest {

  static final long MILL_NUMBER = 4200;
  static final String CLIENT_A = "00012345";
  static final String CLIENT_B = "00067890";
  static final String CLIENT_C = "00099999";
  static final YearMonth SEPTEMBER_2026 = YearMonth.of(2026, 9);
  static final YearMonth OCTOBER_2026 = YearMonth.of(2026, 10);
  static final YearMonth NOVEMBER_2026 = YearMonth.of(2026, 11);
  static final LocalDate OPEN = LocalDate.of(9999, 12, 31);
  static final NotAvailableToAccount NOT_AVAILABLE = new NotAvailableToAccount();

  @Autowired SubmissionMillResolver resolver;
  @Autowired JdbcTemplate jdbcTemplate;

  @BeforeEach
  void startEmpty() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    jdbcTemplate.update("DELETE FROM THE.MILL_AUDIT");
    jdbcTemplate.update("DELETE FROM THE.MILL");
    jdbcTemplate.update("DELETE FROM ISP_SELL_PRICE_ZONE_CODE");
    jdbcTemplate.update(
        "INSERT INTO ISP_SELL_PRICE_ZONE_CODE VALUES "
            + "('01', 'Zone 1', DATE '2000-01-01', DATE '9999-12-31', CURRENT_TIMESTAMP)");
  }

  static ClientScope staff() {
    return ClientScope.from(authorities(IspRoles.ISP_APPROVER));
  }

  static ClientScope submitterFor(String... clientNumbers) {
    Stream<String> clientAuthorities =
        Arrays.stream(clientNumbers)
            .map(number -> IspRoles.FOREST_CLIENT_AUTHORITY_PREFIX + number);
    return ClientScope.from(
        authorities(
            Stream.concat(Stream.of(IspRoles.ISP_SUBMITTER), clientAuthorities)
                .toArray(String[]::new)));
  }

  private static List<GrantedAuthority> authorities(String... names) {
    return Arrays.stream(names)
        .map(SimpleGrantedAuthority::new)
        .map(GrantedAuthority.class::cast)
        .toList();
  }

  void insertVersion(
      long millId,
      long millNumber,
      String clientNumber,
      String clientLocnCode,
      LocalDateTime effective,
      LocalDateTime expiry) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL (MILL_ID, MILL_NUMBER, MILL_NAME, ISP_SELL_PRICE_ZONE_CODE, "
            + "CLIENT_NUMBER, CLIENT_LOCN_CODE, EFFECTIVE_DATE, EXPIRY_DATE, COMMENTS, "
            + "REVISION_COUNT, ENTRY_USERID, ENTRY_TIMESTAMP, UPDATE_USERID, UPDATE_TIMESTAMP) "
            + "VALUES (?, ?, ?, '01', ?, ?, ?, ?, 'Staff note', 3, 'IDIR\\STAFF', "
            + "CURRENT_TIMESTAMP, 'IDIR\\STAFF', CURRENT_TIMESTAMP)",
        millId,
        millNumber,
        "Mill " + millId,
        clientNumber,
        clientLocnCode,
        Timestamp.valueOf(effective),
        Timestamp.valueOf(expiry));
  }

  void insertVersion(
      long millId, long millNumber, String clientNumber, LocalDate effective, LocalDate expiry) {
    insertVersion(
        millId, millNumber, clientNumber, "01", effective.atStartOfDay(), expiry.atStartOfDay());
  }

  void insertReport(long millReportId, long millId, YearMonth reportMonth, String statusCode) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_REPORT VALUES (?, ?, ?, ?, ?, 1)",
        millReportId,
        millId,
        statusCode,
        reportMonth.getYear(),
        reportMonth.getMonthValue());
  }

  SubmissionMillResolution resolve(long millNumber, YearMonth reportMonth, ClientScope scope) {
    return resolver.resolveMillForReportMonth(millNumber, reportMonth, scope);
  }

  static Resolved resolved(SubmissionMillResolution resolution) {
    assertThat(resolution).isInstanceOf(Resolved.class);
    return (Resolved) resolution;
  }

  static long resolvedMillId(SubmissionMillResolution resolution) {
    return resolved(resolution).millId();
  }

  @Nested
  class DifferentOwnersOfOneNumber {

    @BeforeEach
    void millSoldAtTheEndOfSeptember() {
      insertVersion(100, MILL_NUMBER, CLIENT_A, "01", at(2020, 1, 1), at(2026, 9, 30));
      insertVersion(150, MILL_NUMBER, CLIENT_B, "02", at(2026, 10, 1), OPEN.atStartOfDay());
    }

    @Test
    void eachOwnerResolvesOnlyTheMonthsItsVersionOwns() {
      assertThat(resolve(MILL_NUMBER, SEPTEMBER_2026, submitterFor(CLIENT_A)))
          .isEqualTo(
              new Resolved(
                  100,
                  MILL_NUMBER,
                  "Mill 100",
                  CLIENT_A,
                  "01",
                  "01",
                  3,
                  SEPTEMBER_2026,
                  false,
                  false,
                  List.of()));
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)))
          .isEqualTo(NOT_AVAILABLE);

      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_B)))
          .isEqualTo(
              new Resolved(
                  150,
                  MILL_NUMBER,
                  "Mill 150",
                  CLIENT_B,
                  "02",
                  "01",
                  3,
                  OCTOBER_2026,
                  false,
                  false,
                  List.of()));
      assertThat(resolve(MILL_NUMBER, SEPTEMBER_2026, submitterFor(CLIENT_B)))
          .isEqualTo(NOT_AVAILABLE);
    }

    @Test
    void staffResolveWhicheverVersionOwnsTheMonth() {
      assertThat(resolvedMillId(resolve(MILL_NUMBER, SEPTEMBER_2026, staff()))).isEqualTo(100);
      assertThat(resolvedMillId(resolve(MILL_NUMBER, OCTOBER_2026, staff()))).isEqualTo(150);
    }

    @Test
    void anotherClientsSubmitterLearnsNothingAboutEitherVersion() {
      assertThat(resolve(MILL_NUMBER, SEPTEMBER_2026, submitterFor(CLIENT_C)))
          .isEqualTo(NOT_AVAILABLE);
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_C)))
          .isEqualTo(NOT_AVAILABLE);
    }
  }

  @Nested
  class TransferDuringTheMonth {

    @BeforeEach
    void millSoldOnTheFifteenth() {
      insertVersion(100, MILL_NUMBER, CLIENT_A, "01", at(2020, 1, 1), at(2026, 10, 15));
      insertVersion(150, MILL_NUMBER, CLIENT_B, "01", at(2026, 10, 16), OPEN.atStartOfDay());
    }

    @Test
    void theNewOwnerFilesTheWholeMonth() {
      assertThat(resolvedMillId(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_B))))
          .isEqualTo(150);
    }

    @Test
    void theEarlierOwnerCannotFileForAMonthEndingAfterTheirVersionExpires() {
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)))
          .isEqualTo(NOT_AVAILABLE);
      assertThat(resolvedMillId(resolve(MILL_NUMBER, SEPTEMBER_2026, submitterFor(CLIENT_A))))
          .isEqualTo(100);
    }
  }

  @Nested
  class DatesAtTheMonthEnd {

    @Test
    void aVersionExpiringOnTheLastDayOwnsTheMonth() {
      insertVersion(
          100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2026, 10, 31));

      assertThat(resolvedMillId(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A))))
          .isEqualTo(100);
      assertThat(resolve(MILL_NUMBER, NOVEMBER_2026, staff())).isEqualTo(new NoneInEffect());
    }

    @Test
    void aVersionStartingOnTheLastDayOwnsTheWholeMonth() {
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2026, 10, 31), OPEN);

      assertThat(resolvedMillId(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A))))
          .isEqualTo(100);
      assertThat(resolve(MILL_NUMBER, SEPTEMBER_2026, staff())).isEqualTo(new NoneInEffect());
    }

    @Test
    void februaryEndsOnThe29thInALeapYear() {
      insertVersion(
          100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2024, 2, 28));
      insertVersion(150, MILL_NUMBER, CLIENT_B, LocalDate.of(2024, 2, 29), OPEN);

      assertThat(resolvedMillId(resolve(MILL_NUMBER, YearMonth.of(2024, 2), staff())))
          .isEqualTo(150);
      assertThat(resolve(MILL_NUMBER, YearMonth.of(2024, 2), submitterFor(CLIENT_A)))
          .isEqualTo(NOT_AVAILABLE);
      assertThat(resolvedMillId(resolve(MILL_NUMBER, YearMonth.of(2023, 2), staff())))
          .isEqualTo(100);
    }

    @Test
    void februaryEndsOnThe28thInOtherYears() {
      insertVersion(
          100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2026, 2, 28));

      assertThat(
              resolvedMillId(resolve(MILL_NUMBER, YearMonth.of(2026, 2), submitterFor(CLIENT_A))))
          .isEqualTo(100);
      assertThat(resolve(MILL_NUMBER, YearMonth.of(2026, 3), staff()))
          .isEqualTo(new NoneInEffect());
    }

    @Test
    void datesHoldingATimeOfDayCountByTheirDateOnly() {
      // Expires at the first moment of the last day: still in effect on that day.
      insertVersion(100, 4201, CLIENT_A, "01", at(2020, 1, 1), at(2026, 10, 31));
      // Starts late on the last day: in effect on that day.
      insertVersion(
          110,
          4202,
          CLIENT_A,
          "01",
          LocalDateTime.of(2026, 10, 31, 23, 59, 0),
          OPEN.atStartOfDay());
      // Expires a second before the last day: not in effect on it.
      insertVersion(
          120, 4203, CLIENT_A, "01", at(2020, 1, 1), LocalDateTime.of(2026, 10, 30, 23, 59, 59));
      // Starts at noon on the first day after the month: not in effect on its last day.
      insertVersion(
          130, 4204, CLIENT_A, "01", LocalDateTime.of(2026, 11, 1, 12, 0, 0), OPEN.atStartOfDay());

      assertThat(resolvedMillId(resolve(4201, OCTOBER_2026, submitterFor(CLIENT_A))))
          .isEqualTo(100);
      assertThat(resolvedMillId(resolve(4202, OCTOBER_2026, submitterFor(CLIENT_A))))
          .isEqualTo(110);
      assertThat(resolve(4203, OCTOBER_2026, staff())).isEqualTo(new NoneInEffect());
      assertThat(resolve(4204, OCTOBER_2026, staff())).isEqualTo(new NoneInEffect());
    }

    @Test
    void anExpiredVersionNeverResolvesEvenWhenItComesFirst() {
      // The expired version has the lower ID and the earlier effective date, so a first match by
      // either would pick it.
      insertVersion(
          50, MILL_NUMBER, CLIENT_A, LocalDate.of(2010, 1, 1), LocalDate.of(2015, 12, 31));
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2016, 1, 1), OPEN);

      assertThat(resolvedMillId(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A))))
          .isEqualTo(100);
    }

    @Test
    void onlyExpiredVersionsMeanNoneInEffectForStaffAndNotAvailableForTheirFormerOwner() {
      insertVersion(
          50, MILL_NUMBER, CLIENT_A, LocalDate.of(2010, 1, 1), LocalDate.of(2015, 12, 31));

      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, staff())).isEqualTo(new NoneInEffect());
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)))
          .isEqualTo(NOT_AVAILABLE);
    }
  }

  @Nested
  class OverlappingVersions {

    @Test
    void versionsOfTwoClientsInEffectTogetherAreAmbiguousOnlyToSomeoneWhoSeesBoth() {
      // Recorded before Mills refused overlaps; nothing in the database prevents them.
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertVersion(150, MILL_NUMBER, CLIENT_B, LocalDate.of(2026, 6, 1), OPEN);

      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, staff())).isEqualTo(new SeveralInEffect());
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A, CLIENT_B)))
          .isEqualTo(new SeveralInEffect());
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)))
          .isEqualTo(NOT_AVAILABLE);
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_B)))
          .isEqualTo(NOT_AVAILABLE);
      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_C)))
          .isEqualTo(NOT_AVAILABLE);
      // Before the overlap starts, one version owns the month.
      assertThat(
              resolvedMillId(resolve(MILL_NUMBER, YearMonth.of(2026, 5), submitterFor(CLIENT_A))))
          .isEqualTo(100);
    }

    @Test
    void twoVersionsOfTheSameClientInEffectTogetherAreAmbiguousToThatClient() {
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertVersion(150, MILL_NUMBER, CLIENT_A, LocalDate.of(2026, 6, 1), OPEN);

      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)))
          .isEqualTo(new SeveralInEffect());
    }
  }

  @Nested
  class ClientsAndLocations {

    @Test
    void oneGrantCoversEveryLocationOfTheClient() {
      insertVersion(100, 4201, CLIENT_A, "01", at(2020, 1, 1), OPEN.atStartOfDay());
      insertVersion(110, 4202, CLIENT_A, "02", at(2020, 1, 1), OPEN.atStartOfDay());

      Resolved first = resolved(resolve(4201, OCTOBER_2026, submitterFor(CLIENT_A)));
      Resolved second = resolved(resolve(4202, OCTOBER_2026, submitterFor(CLIENT_A)));

      assertThat(first.clientLocnCode()).isEqualTo("01");
      assertThat(second.clientLocnCode()).isEqualTo("02");
    }

    @Test
    void aMoveBetweenLocationsOfOneClientResolvesTheLocationThatOwnsTheMonth() {
      insertVersion(100, MILL_NUMBER, CLIENT_A, "01", at(2020, 1, 1), at(2026, 9, 30));
      insertVersion(150, MILL_NUMBER, CLIENT_A, "03", at(2026, 10, 1), OPEN.atStartOfDay());

      assertThat(resolved(resolve(MILL_NUMBER, SEPTEMBER_2026, submitterFor(CLIENT_A))))
          .extracting(Resolved::millId, Resolved::clientLocnCode)
          .containsExactly(100L, "01");
      assertThat(resolved(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A))))
          .extracting(Resolved::millId, Resolved::clientLocnCode)
          .containsExactly(150L, "03");
    }

    @Test
    void aDelegateReportsForEveryClientTheyHoldAGrantForAndNoOther() {
      insertVersion(100, 4201, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertVersion(110, 4202, CLIENT_B, LocalDate.of(2020, 1, 1), OPEN);
      insertVersion(120, 4203, CLIENT_C, LocalDate.of(2020, 1, 1), OPEN);
      ClientScope agentForAAndB = submitterFor(CLIENT_A, CLIENT_B);

      assertThat(resolved(resolve(4201, OCTOBER_2026, agentForAAndB)).clientNumber())
          .isEqualTo(CLIENT_A);
      assertThat(resolved(resolve(4202, OCTOBER_2026, agentForAAndB)).clientNumber())
          .isEqualTo(CLIENT_B);
      assertThat(resolve(4203, OCTOBER_2026, agentForAAndB)).isEqualTo(NOT_AVAILABLE);
    }

    @Test
    void clientNumbersKeepTheirLeadingZerosAndMatchOnlyAsWritten() {
      insertVersion(100, 4201, "00012345", LocalDate.of(2020, 1, 1), OPEN);
      // A malformed row without the leading zeros matches no eight-digit grant.
      insertVersion(110, 4202, "12345", LocalDate.of(2020, 1, 1), OPEN);

      assertThat(resolved(resolve(4201, OCTOBER_2026, submitterFor("00012345"))).clientNumber())
          .isEqualTo("00012345");
      assertThat(resolve(4202, OCTOBER_2026, submitterFor("00012345"))).isEqualTo(NOT_AVAILABLE);
      assertThat(resolved(resolve(4202, OCTOBER_2026, staff())).clientNumber()).isEqualTo("12345");
    }
  }

  @Nested
  class ReportMonth {

    @Test
    void theMonthIsApprovedOnlyWhenThisVersionHasAnApprovedReportForIt() {
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertVersion(200, 4300, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertReport(1, 100, SEPTEMBER_2026, "APP");
      insertReport(2, 100, OCTOBER_2026, "PRO");
      insertReport(3, 200, NOVEMBER_2026, "APP");

      ClientScope submitter = submitterFor(CLIENT_A);
      assertThat(resolved(resolve(MILL_NUMBER, SEPTEMBER_2026, submitter)).reportMonthApproved())
          .isTrue();
      assertThat(resolved(resolve(MILL_NUMBER, OCTOBER_2026, submitter)).reportMonthApproved())
          .isFalse();
      assertThat(resolved(resolve(MILL_NUMBER, NOVEMBER_2026, submitter)).reportMonthApproved())
          .isFalse();
      // Another year's September is another month.
      assertThat(
              resolved(resolve(MILL_NUMBER, YearMonth.of(2025, 9), submitter))
                  .reportMonthApproved())
          .isFalse();
    }

    @Test
    void aReportOnAnotherVersionOfTheSameClientIsReportedAsAConflict() {
      insertVersion(
          50, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2026, 10, 15));
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2026, 10, 16), OPEN);
      insertReport(1, 50, OCTOBER_2026, "PRO");

      Resolved october = resolved(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)));

      assertThat(october.millId()).isEqualTo(100);
      assertThat(october.anotherVersionHasReportForMonth()).isTrue();
      assertThat(october.reportMonthApproved()).isFalse();
    }

    @Test
    void aReportOnAnotherClientsVersionOfTheNumberIsNeverDisclosedToASubmitter() {
      // The earlier owner reported October before the transfer on the 16th was recorded.
      insertVersion(
          50, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2026, 10, 15));
      insertVersion(100, MILL_NUMBER, CLIENT_B, LocalDate.of(2026, 10, 16), OPEN);
      insertReport(1, 50, OCTOBER_2026, "APP");

      assertThat(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_B)))
          .isEqualTo(NOT_AVAILABLE);
      assertThat(resolved(resolve(MILL_NUMBER, OCTOBER_2026, staff())))
          .extracting(
              Resolved::millId,
              Resolved::reportMonthApproved,
              Resolved::anotherVersionHasReportForMonth)
          .containsExactly(100L, false, true);
      assertThat(
              resolved(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A, CLIENT_B)))
                  .anotherVersionHasReportForMonth())
          .isTrue();
      // The earlier owner's report is for October only.
      assertThat(
              resolved(resolve(MILL_NUMBER, NOVEMBER_2026, submitterFor(CLIENT_B)))
                  .anotherVersionHasReportForMonth())
          .isFalse();
    }
  }

  @Nested
  class WhatEachUserLearns {

    @BeforeEach
    void millsInEveryState() {
      // 4201: client A's mill, in effect
      insertVersion(100, 4201, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      // 4202: client A's mill, expired before October
      insertVersion(110, 4202, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2026, 9, 30));
      // 4203: clients A and B both in effect
      insertVersion(120, 4203, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertVersion(121, 4203, CLIENT_B, LocalDate.of(2026, 1, 1), OPEN);
      // 4204: client A's mill with October approved
      insertVersion(130, 4204, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
      insertReport(1, 130, OCTOBER_2026, "APP");
      // 4205: client C's mill, whose October the previous owner A already reported
      insertVersion(140, 4205, CLIENT_A, LocalDate.of(2020, 1, 1), LocalDate.of(2026, 10, 15));
      insertVersion(141, 4205, CLIENT_C, LocalDate.of(2026, 10, 16), OPEN);
      insertReport(2, 140, OCTOBER_2026, "PRO");
      // 4299: no versions at all
    }

    @Test
    void anOutsiderGetsTheSameAnswerWhateverTheRowsHold() {
      ClientScope outsider = submitterFor(CLIENT_B);

      for (long millNumber : List.of(4201L, 4202L, 4203L, 4204L, 4205L, 4299L)) {
        assertThat(resolve(millNumber, OCTOBER_2026, outsider))
            .as("mill number %d", millNumber)
            .isEqualTo(NOT_AVAILABLE);
      }
    }

    @Test
    void staffSeeTheStateOfEveryMill() {
      assertThat(resolvedMillId(resolve(4201, OCTOBER_2026, staff()))).isEqualTo(100);
      assertThat(resolve(4202, OCTOBER_2026, staff())).isEqualTo(new NoneInEffect());
      assertThat(resolve(4203, OCTOBER_2026, staff())).isEqualTo(new SeveralInEffect());
      assertThat(resolved(resolve(4204, OCTOBER_2026, staff())).reportMonthApproved()).isTrue();
      assertThat(resolved(resolve(4205, OCTOBER_2026, staff())).anotherVersionHasReportForMonth())
          .isTrue();
      assertThat(resolve(4299, OCTOBER_2026, staff())).isEqualTo(new NoneInEffect());
    }

    @Test
    void anOwnerLearnsOnlyAboutTheirOwnVersions() {
      ClientScope ownerA = submitterFor(CLIENT_A);

      assertThat(resolvedMillId(resolve(4201, OCTOBER_2026, ownerA))).isEqualTo(100);
      assertThat(resolved(resolve(4204, OCTOBER_2026, ownerA)).reportMonthApproved()).isTrue();
      // Expired, shared with another client, or no longer theirs: the outsider's answer.
      assertThat(resolve(4202, OCTOBER_2026, ownerA)).isEqualTo(NOT_AVAILABLE);
      assertThat(resolve(4203, OCTOBER_2026, ownerA)).isEqualTo(NOT_AVAILABLE);
      assertThat(resolve(4205, OCTOBER_2026, ownerA)).isEqualTo(NOT_AVAILABLE);
      // The new owner cannot see that the previous owner reported the month.
      assertThat(resolve(4205, OCTOBER_2026, submitterFor(CLIENT_C))).isEqualTo(NOT_AVAILABLE);
    }
  }

  @Nested
  class FinalSave {

    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach
    void millOfClientA() {
      insertVersion(
          50, MILL_NUMBER, CLIENT_B, LocalDate.of(2010, 1, 1), LocalDate.of(2019, 12, 31));
      insertVersion(100, MILL_NUMBER, CLIENT_A, LocalDate.of(2020, 1, 1), OPEN);
    }

    SubmissionMillResolution finalSave(ClientScope scope, PreviewedSubmissionMill previewedMill) {
      return new TransactionTemplate(transactionManager)
          .execute(
              status ->
                  resolver.lockAndResolveMillForFinalSave(
                      MILL_NUMBER, OCTOBER_2026, scope, previewedMill));
    }

    PreviewedSubmissionMill preview(ClientScope scope) {
      return resolved(resolve(MILL_NUMBER, OCTOBER_2026, scope)).asPreviewed();
    }

    @Test
    void confirmsAnUnchangedMillAndHoldsEveryVersionOfItsNumberUntilTheSaveEnds() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A));

      List<Throwable> blockedChanges =
          new TransactionTemplate(transactionManager)
              .execute(
                  status -> {
                    assertThat(
                            resolver.lockAndResolveMillForFinalSave(
                                MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A), previewed))
                        .isEqualTo(resolve(MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A)));
                    return Arrays.asList(
                        changeCommentsFromAnotherSession(100),
                        changeCommentsFromAnotherSession(50));
                  });

      assertThat(blockedChanges)
          .allSatisfy(
              failure ->
                  assertThat(failure)
                      .isInstanceOf(SQLException.class)
                      .hasMessageContaining("Timeout trying to lock"));
      assertThat(changeCommentsFromAnotherSession(100)).isNull();
    }

    @Test
    void refusesToRunOutsideATransaction() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A));

      assertThatThrownBy(
              () ->
                  resolver.lockAndResolveMillForFinalSave(
                      MILL_NUMBER, OCTOBER_2026, submitterFor(CLIENT_A), previewed))
          .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void aGrantRemovedSinceThePreviewMakesTheMillUnavailable() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A, CLIENT_B));

      assertThat(finalSave(submitterFor(CLIENT_B), previewed)).isEqualTo(NOT_AVAILABLE);
    }

    @Test
    void aMillReassignedSinceThePreviewIsUnavailableToItsFormerOwner() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A));
      jdbcTemplate.update(
          "UPDATE THE.MILL SET CLIENT_NUMBER = ?, REVISION_COUNT = REVISION_COUNT + 1 "
              + "WHERE MILL_ID = 100",
          CLIENT_B);

      assertThat(finalSave(submitterFor(CLIENT_A), previewed)).isEqualTo(NOT_AVAILABLE);
      assertThatThrownBy(() -> finalSave(submitterFor(CLIENT_A, CLIENT_B), previewed))
          .isInstanceOf(StaleRevisionException.class)
          .hasMessage(
              "Mill 4200 changed after your preview, so nothing was saved. Preview the file"
                  + " again.");
    }

    @Test
    void aClientChangedWithoutANewRevisionIsStillStale() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A, CLIENT_B));
      jdbcTemplate.update("UPDATE THE.MILL SET CLIENT_NUMBER = ? WHERE MILL_ID = 100", CLIENT_B);

      assertThatThrownBy(() -> finalSave(submitterFor(CLIENT_A, CLIENT_B), previewed))
          .isInstanceOf(StaleRevisionException.class);
    }

    @Test
    void anyOtherChangeToTheMillSinceThePreviewIsStale() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A));
      jdbcTemplate.update(
          "UPDATE THE.MILL SET MILL_NAME = 'Renamed', REVISION_COUNT = REVISION_COUNT + 1 "
              + "WHERE MILL_ID = 100");

      assertThatThrownBy(() -> finalSave(submitterFor(CLIENT_A), previewed))
          .isInstanceOf(StaleRevisionException.class);
    }

    @Test
    void aNewVersionThatTookOverSinceThePreviewIsStale() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A));
      jdbcTemplate.update(
          "UPDATE THE.MILL SET EXPIRY_DATE = DATE '2026-09-30' WHERE MILL_ID = 100");
      insertVersion(150, MILL_NUMBER, CLIENT_A, LocalDate.of(2026, 10, 1), OPEN);

      assertThatThrownBy(() -> finalSave(submitterFor(CLIENT_A), previewed))
          .isInstanceOf(StaleRevisionException.class);
    }

    @Test
    void readsTheMonthAgainUnderTheLock() {
      PreviewedSubmissionMill previewed = preview(submitterFor(CLIENT_A));
      insertReport(1, 100, OCTOBER_2026, "APP");

      assertThat(resolved(finalSave(submitterFor(CLIENT_A), previewed)).reportMonthApproved())
          .isTrue();
    }

    /**
     * Tries to change the mill from a second connection that waits at most 200 ms for a lock.
     * Returns the failure, or null when the change went through.
     */
    Throwable changeCommentsFromAnotherSession(long millId) {
      try (Connection otherSession =
              DriverManager.getConnection(
                  "jdbc:h2:mem:submission-mill;MODE=Oracle;DB_CLOSE_DELAY=-1", "sa", "");
          Statement statement = otherSession.createStatement()) {
        statement.execute("SET LOCK_TIMEOUT 200");
        statement.executeUpdate(
            "UPDATE THE.MILL SET COMMENTS = 'Changed elsewhere' WHERE MILL_ID = " + millId);
        return null;
      } catch (SQLException failure) {
        return failure;
      }
    }
  }

  static LocalDateTime at(int year, int month, int day) {
    return LocalDate.of(year, month, day).atStartOfDay();
  }
}
