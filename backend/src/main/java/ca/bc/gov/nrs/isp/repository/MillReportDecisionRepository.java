package ca.bc.gov.nrs.isp.repository;

import static ca.bc.gov.nrs.isp.repository.LumberReferenceRepository.inEffect;
import static ca.bc.gov.nrs.isp.repository.SubmissionListRepository.nullableLong;

import ca.bc.gov.nrs.isp.millreportvalidation.StoredChipLine;
import ca.bc.gov.nrs.isp.millreportvalidation.StoredLumberLine;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What staff decisions on a mill report read and change: the submission, its report and its lines.
 * Call every method inside the decision's transaction.
 *
 * Nothing here writes an audit table. Triggers record each change to a submission or report and
 * each deleted line. No trigger records a deleted {@code MILL_REPORT}, whose last audit row is its
 * last change; the rejected submission's own audit rows still name the report it had.
 */
@Repository
@Profile("oracle")
public class MillReportDecisionRepository {

  /** A submission as a decision finds it. The report ID is null once it has been detached. */
  public record LockedSubmission(
      long millReportSubmissionId,
      Long millReportId,
      Long submissionId,
      String submissionStatusCode,
      int revisionCount,
      String updateUserid) {}

  /** A report as a decision finds it. */
  public record LockedReport(
      long millReportId,
      long millId,
      String millReportStatusCode,
      int reportYear,
      int reportMonth) {}

  private static final String LUMBER_LINES_SQL =
      """
      SELECT d.CANADIAN_LUMBER_STANDARD_IND, d.ISP_TREE_SPECIES_ID, d.LUMBER_PRODUCT_CODE,
          d.LUMBER_GRADE_CODE, d.GRADE_DESCRIPTION, d.ISP_LUMBER_VOL_CONV_FACTOR_ID, d.THICKNESS,
          d.WIDTH, d.VOLUME, d.TOTAL_SALES, d.AVERAGE_UNIT_PRICE, d.OVERRIDE_IND,
          f.ISP_ALLOWABLE_VOLUME_UNIT, f.LUMBER_FINISH_TYPE_CODE,
          COALESCE(s.SCALE_SPECIES_CODE, s.ISP_SPECIES_CODE) AS SPECIES_CODE,
          CASE WHEN s.ALLOWABLE_LUMBER_SPECIES_IND = 'Y' AND %s
              THEN 'Y' ELSE 'N' END AS SPECIES_ALLOWED_IND,
          CASE WHEN %s THEN 'Y' ELSE 'N' END AS PRODUCT_IN_EFFECT_IND,
          CASE WHEN %s
              AND (f.MIN_THICKNESS IS NULL OR f.MIN_THICKNESS <= d.THICKNESS)
              AND (f.MAX_THICKNESS IS NULL OR f.MAX_THICKNESS >= d.THICKNESS)
              AND (f.MIN_WIDTH IS NULL OR f.MIN_WIDTH <= d.WIDTH)
              AND (f.MAX_WIDTH IS NULL OR f.MAX_WIDTH >= d.WIDTH)
              THEN 'Y' ELSE 'N' END AS VOLUME_CODE_FITS_IND
      FROM THE.MILL_REPORT_LUMBER_DETAIL d
      LEFT JOIN THE.ISP_TREE_SPECIES s ON s.ISP_TREE_SPECIES_ID = d.ISP_TREE_SPECIES_ID
      LEFT JOIN THE.LUMBER_PRODUCT_CODE p ON p.LUMBER_PRODUCT_CODE = d.LUMBER_PRODUCT_CODE
      LEFT JOIN THE.ISP_LUMBER_VOL_CONV_FACTOR f
          ON f.ISP_LUMBER_VOL_CONV_FACTOR_ID = d.ISP_LUMBER_VOL_CONV_FACTOR_ID
      WHERE d.MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId
      ORDER BY d.MILL_REPORT_LUMBER_DETAIL_ID
      """
          .formatted(inEffect("s"), inEffect("p"), inEffect("f"));

  private static final String CHIP_LINES_SQL =
      """
      SELECT d.ISP_CHIP_VOL_CONV_FACTOR_ID, d.ISP_CHIP_ROLLUP_CODE, d.DESTINATION_DESCRIPTION,
          d.WHOLE_LOG_IND, d.VOLUME, d.TOTAL_SALES, d.AVERAGE_UNIT_PRICE, d.OVERRIDE_IND,
          c.CHIP_DESTINATION_CODE,
          CASE WHEN %s THEN 'Y' ELSE 'N' END AS VOLUME_CODE_IN_EFFECT_IND
      FROM THE.MILL_REPORT_CHIP_DETAIL d
      LEFT JOIN THE.ISP_CHIP_VOL_CONV_FACTOR f
          ON f.ISP_CHIP_VOL_CONV_FACTOR_ID = d.ISP_CHIP_VOL_CONV_FACTOR_ID
      LEFT JOIN THE.CHIP_DESTINATION c ON c.CHIP_DESTINATION_ID = d.CHIP_DESTINATION_ID
      WHERE d.MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId
      ORDER BY d.MILL_REPORT_CHIP_DETAIL_ID
      """
          .formatted(inEffect("f"));

  private final NamedParameterJdbcTemplate jdbcTemplate;

  public MillReportDecisionRepository(NamedParameterJdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  /**
   * The submission, locked until the transaction ends. A second decision on it waits here, then
   * reads what the first one left.
   */
  public Optional<LockedSubmission> lockSubmission(long millReportSubmissionId) {
    return jdbcTemplate
        .query(
            "SELECT MILL_REPORT_ID, SUBMISSION_ID, ISP_SUBMISSION_STATUS_CODE, REVISION_COUNT, "
                + "UPDATE_USERID FROM THE.MILL_REPORT_SUBMISSION "
                + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId FOR UPDATE",
            Map.of("millReportSubmissionId", millReportSubmissionId),
            (rs, rowNum) ->
                new LockedSubmission(
                    millReportSubmissionId,
                    nullableLong(rs, "MILL_REPORT_ID"),
                    nullableLong(rs, "SUBMISSION_ID"),
                    rs.getString("ISP_SUBMISSION_STATUS_CODE"),
                    rs.getInt("REVISION_COUNT"),
                    rs.getString("UPDATE_USERID")))
        .stream()
        .findFirst();
  }

  /** The report, locked until the transaction ends. */
  public LockedReport lockReport(long millReportId) {
    return jdbcTemplate.queryForObject(
        "SELECT MILL_ID, ISP_MILL_REPORT_STATUS_CODE, REPORT_YEAR, REPORT_MONTH "
            + "FROM THE.MILL_REPORT WHERE MILL_REPORT_ID = :millReportId FOR UPDATE",
        Map.of("millReportId", millReportId),
        (rs, rowNum) ->
            new LockedReport(
                millReportId,
                rs.getLong("MILL_ID"),
                rs.getString("ISP_MILL_REPORT_STATUS_CODE"),
                rs.getInt("REPORT_YEAR"),
                rs.getInt("REPORT_MONTH")));
  }

  /** The submission's lumber lines, in the order they were stored. */
  public List<StoredLumberLine> findLumberLines(
      long millReportSubmissionId, LocalDate referenceDate) {
    return jdbcTemplate.query(
        LUMBER_LINES_SQL,
        Map.of("millReportSubmissionId", millReportSubmissionId, "referenceDate", referenceDate),
        (rs, rowNum) ->
            new StoredLumberLine(
                rs.getString("CANADIAN_LUMBER_STANDARD_IND"),
                nullableLong(rs, "ISP_TREE_SPECIES_ID"),
                rs.getString("SPECIES_CODE"),
                isYes(rs, "SPECIES_ALLOWED_IND"),
                rs.getString("LUMBER_PRODUCT_CODE"),
                isYes(rs, "PRODUCT_IN_EFFECT_IND"),
                rs.getString("LUMBER_GRADE_CODE"),
                rs.getString("GRADE_DESCRIPTION"),
                rs.getString("ISP_LUMBER_VOL_CONV_FACTOR_ID"),
                isYes(rs, "VOLUME_CODE_FITS_IND"),
                rs.getString("ISP_ALLOWABLE_VOLUME_UNIT"),
                rs.getString("LUMBER_FINISH_TYPE_CODE"),
                nullableInteger(rs, "THICKNESS"),
                nullableInteger(rs, "WIDTH"),
                rs.getBigDecimal("VOLUME"),
                rs.getBigDecimal("TOTAL_SALES"),
                rs.getBigDecimal("AVERAGE_UNIT_PRICE"),
                isYes(rs, "OVERRIDE_IND")));
  }

  /** The submission's chip lines, in the order they were stored. */
  public List<StoredChipLine> findChipLines(long millReportSubmissionId, LocalDate referenceDate) {
    return jdbcTemplate.query(
        CHIP_LINES_SQL,
        Map.of("millReportSubmissionId", millReportSubmissionId, "referenceDate", referenceDate),
        (rs, rowNum) ->
            new StoredChipLine(
                rs.getString("ISP_CHIP_VOL_CONV_FACTOR_ID"),
                isYes(rs, "VOLUME_CODE_IN_EFFECT_IND"),
                rs.getString("ISP_CHIP_ROLLUP_CODE"),
                rs.getString("CHIP_DESTINATION_CODE"),
                rs.getString("DESTINATION_DESCRIPTION"),
                isYes(rs, "WHOLE_LOG_IND") ? "Y" : "N",
                rs.getBigDecimal("VOLUME"),
                rs.getBigDecimal("TOTAL_SALES"),
                rs.getBigDecimal("AVERAGE_UNIT_PRICE"),
                isYes(rs, "OVERRIDE_IND")));
  }

  /** Marks the submission complete and its report approved. */
  public void approve(long millReportSubmissionId, long millReportId, String auditUserId) {
    jdbcTemplate.update(
        "UPDATE THE.MILL_REPORT_SUBMISSION SET ISP_SUBMISSION_STATUS_CODE = 'COM', "
            + "REVISION_COUNT = REVISION_COUNT + 1, UPDATE_USERID = :auditUserId, "
            + "UPDATE_TIMESTAMP = CURRENT_TIMESTAMP "
            + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId",
        Map.of("millReportSubmissionId", millReportSubmissionId, "auditUserId", auditUserId));
    jdbcTemplate.update(
        "UPDATE THE.MILL_REPORT SET ISP_MILL_REPORT_STATUS_CODE = 'APP', "
            + "REVISION_COUNT = REVISION_COUNT + 1, UPDATE_USERID = :auditUserId, "
            + "UPDATE_TIMESTAMP = CURRENT_TIMESTAMP WHERE MILL_REPORT_ID = :millReportId",
        Map.of("millReportId", millReportId, "auditUserId", auditUserId));
  }

  /**
   * Marks the submission rejected, detaches it from its report, and deletes the report, the lines
   * and their flags, so nothing it reported is counted anywhere. The submission stays, with its
   * tracking number, contact and the reason in {@code COMMENTS}, as the record of the rejection.
   *
   * The order follows the foreign keys: the submission refers to the report, and flags to lines.
   * A report another submission still refers to cannot be deleted, which undoes the rejection.
   */
  public void rejectAndDeleteReport(
      LockedSubmission submission, String rejectionReason, String auditUserId) {
    MapSqlParameterSource parameters =
        new MapSqlParameterSource()
            .addValue("millReportSubmissionId", submission.millReportSubmissionId())
            .addValue("millReportId", submission.millReportId())
            .addValue("rejectionReason", rejectionReason)
            .addValue("auditUserId", auditUserId);
    jdbcTemplate.update(
        "UPDATE THE.MILL_REPORT_SUBMISSION SET ISP_SUBMISSION_STATUS_CODE = 'REJ', "
            + "MILL_REPORT_ID = NULL, COMMENTS = :rejectionReason, "
            + "REVISION_COUNT = REVISION_COUNT + 1, UPDATE_USERID = :auditUserId, "
            + "UPDATE_TIMESTAMP = CURRENT_TIMESTAMP "
            + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId",
        parameters);
    jdbcTemplate.update(
        "DELETE FROM THE.MILL_REPORT_FLAG WHERE MILL_REPORT_LUMBER_DETAIL_ID IN "
            + "(SELECT MILL_REPORT_LUMBER_DETAIL_ID FROM THE.MILL_REPORT_LUMBER_DETAIL "
            + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId) "
            + "OR MILL_REPORT_CHIP_DETAIL_ID IN "
            + "(SELECT MILL_REPORT_CHIP_DETAIL_ID FROM THE.MILL_REPORT_CHIP_DETAIL "
            + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId)",
        parameters);
    jdbcTemplate.update(
        "DELETE FROM THE.MILL_REPORT_LUMBER_DETAIL "
            + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId",
        parameters);
    jdbcTemplate.update(
        "DELETE FROM THE.MILL_REPORT_CHIP_DETAIL "
            + "WHERE MILL_REPORT_SUBMISSION_ID = :millReportSubmissionId",
        parameters);
    jdbcTemplate.update(
        "DELETE FROM THE.MILL_REPORT WHERE MILL_REPORT_ID = :millReportId", parameters);
  }

  private static Integer nullableInteger(ResultSet rs, String column) throws SQLException {
    int value = rs.getInt(column);
    return rs.wasNull() ? null : value;
  }

  private static boolean isYes(ResultSet rs, String column) throws SQLException {
    return "Y".equals(rs.getString(column));
  }
}
