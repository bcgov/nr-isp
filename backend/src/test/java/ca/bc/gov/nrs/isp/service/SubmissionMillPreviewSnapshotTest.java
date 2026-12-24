package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;

import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.Resolved;
import java.time.YearMonth;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A preview answers from one moment, even when a mill is given to another client, with an approved
 * report, between its first query and its next.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:preview-snapshot;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-schema.sql"
    })
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
class SubmissionMillPreviewSnapshotTest {

  @Autowired private SubmissionMillResolver resolver;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private TransactionTemplate transactionTemplate;
  @MockitoSpyBean private MillRepository millRepository;

  @BeforeEach
  void millReassignedAfterTheFirstQuery() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    jdbcTemplate.update("DELETE FROM THE.MILL");
    jdbcTemplate.update(
        "INSERT INTO THE.MILL VALUES (50, 4200, 'Mill', NULL, '00012345', '01', "
            + "DATE '2020-01-01', DATE '9999-12-31', NULL, 1, 'SYSTEM', CURRENT_TIMESTAMP, "
            + "'SYSTEM', CURRENT_TIMESTAMP)");
    doAnswer(
            query -> {
              Object versionsInEffect = query.callRealMethod();
              // Another thread, so that it commits outside the preview's transaction.
              CompletableFuture.runAsync(
                      () -> {
                        jdbcTemplate.update("UPDATE THE.MILL SET CLIENT_NUMBER = '00067890'");
                        jdbcTemplate.update(
                            "INSERT INTO THE.MILL_REPORT VALUES (1, 50, 'APP', 2026, 10, 1)");
                      })
                  .join();
              return versionsInEffect;
            })
        .when(millRepository)
        .findVersionsInEffectOn(anyLong(), any());
  }

  private Resolved preview() {
    return (Resolved)
        resolver.resolveMillForReportMonth(
            4200, YearMonth.of(2026, 10), SubmissionMillResolverTest.submitterFor("00012345"));
  }

  @Test
  void aPreviewOnItsOwnIgnoresTheLaterReport() {
    Resolved resolved = preview();

    assertThat(resolved.clientNumber()).isEqualTo("00012345");
    assertThat(resolved.reportMonthApproved()).isFalse();
    assertThat(resolved.reportsAlreadyFiledForMonth()).isEmpty();
  }

  @Test
  void aPreviewInsideACallersTransactionIgnoresTheLaterReport() {
    Resolved resolved = transactionTemplate.execute(status -> preview());

    assertThat(resolved.clientNumber()).isEqualTo("00012345");
    assertThat(resolved.reportMonthApproved()).isFalse();
    assertThat(resolved.reportsAlreadyFiledForMonth()).isEmpty();
  }
}
