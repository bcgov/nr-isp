package ca.bc.gov.nrs.isp.repository;

import ca.bc.gov.nrs.isp.dto.InboxFilters;
import ca.bc.gov.nrs.isp.dto.InboxSubmission;
import ca.bc.gov.nrs.isp.dto.SearchFilters;
import ca.bc.gov.nrs.isp.dto.SearchSubmission;
import ca.bc.gov.nrs.isp.dto.StatusCode;
import ca.bc.gov.nrs.isp.dto.SubmissionSource;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

/**
 * The staff Inbox and Search: mill report submissions with their report and mill. Each list joins
 * only many-to-one tables, so a submission is exactly one row however many lines and flags it has.
 * Inbox flags are read by a second query for the submissions on the page.
 */
@Repository
@Profile("oracle")
public class SubmissionListRepository {

  /** A list's order: one of the sort fields the list allows, ascending or descending. */
  public record SortOrder(String field, boolean descending) {
    public void requireAllowed(Set<String> allowedFields) {
      if (!allowedFields.contains(field)) {
        throw new ValidationConstraintViolationException(
            "This list cannot be sorted by " + field + ".");
      }
    }
  }

  /**
   * A rejected submission keeps this status after staff rejection detaches it from its report
   * ({@code MILL_REPORT_ID} set to null). Filtering on it is the only way the Inbox shows such
   * rows.
   */
  static final String REJECTED_SUBMISSION_STATUS = "REJ";

  /** Oracle refuses an IN list of more than 1,000 values. */
  private static final int MAX_IN_LIST_SIZE = 1000;

  private static final Map<String, List<String>> COMMON_SORT_COLUMNS =
      Map.of(
          "millReportSubmissionId", List.of("mrs.MILL_REPORT_SUBMISSION_ID"),
          "millReportId", List.of("mrs.MILL_REPORT_ID"),
          "submissionId", List.of("mrs.SUBMISSION_ID"),
          "reportMonth", List.of("mr.REPORT_YEAR", "mr.REPORT_MONTH"),
          "millNumber", List.of("m.MILL_NUMBER"),
          "ispSellPriceZoneCode", List.of("m.ISP_SELL_PRICE_ZONE_CODE"),
          "contactName", List.of("mrs.CONTACT_NAME"),
          "contactPhoneNumber", List.of("mrs.CONTACT_PHONE_NUMBER"));

  private static final Map<String, List<String>> INBOX_SORT_COLUMNS =
      withCommonSortColumns(
          Map.of("submissionStatusCode", List.of("mrs.ISP_SUBMISSION_STATUS_CODE")));

  private static final Map<String, List<String>> SEARCH_SORT_COLUMNS =
      withCommonSortColumns(
          Map.of(
              "millReportStatusCode", List.of("mr.ISP_MILL_REPORT_STATUS_CODE"),
              "millReportUpdateUserid", List.of("mr.UPDATE_USERID")));

  public static final Set<String> INBOX_SORT_FIELDS = INBOX_SORT_COLUMNS.keySet();
  public static final Set<String> SEARCH_SORT_FIELDS = SEARCH_SORT_COLUMNS.keySet();

  /** Newest report month first. */
  private static final String DEFAULT_ORDER =
      "mr.REPORT_YEAR DESC NULLS LAST, mr.REPORT_MONTH DESC NULLS LAST";

  /** Unique, so rows tied on the chosen sort keep the same order on every page. */
  private static final String TIEBREAKER = "mrs.MILL_REPORT_SUBMISSION_ID DESC";

  private static final String COMMON_COLUMNS =
      "mrs.MILL_REPORT_SUBMISSION_ID, mrs.MILL_REPORT_ID, mrs.SUBMISSION_ID, mrs.CONTACT_NAME, "
          + "mrs.CONTACT_PHONE_NUMBER, mr.REPORT_YEAR, mr.REPORT_MONTH, m.MILL_NUMBER, "
          + "m.MILL_NAME, m.ISP_SELL_PRICE_ZONE_CODE";

  private static final String INBOX_COLUMNS =
      COMMON_COLUMNS + ", mrs.ISP_SUBMISSION_STATUS_CODE, mrs.REVISION_COUNT";

  private static final String SEARCH_COLUMNS =
      COMMON_COLUMNS + ", mr.ISP_MILL_REPORT_STATUS_CODE, mr.UPDATE_USERID";

  /**
   * Flags on the submission itself, then on its lumber lines, then on its chip lines. A line
   * marked as overridden hides its flags.
   */
  private static final String FLAG_MESSAGES_SQL =
      """
      SELECT flags.MILL_REPORT_SUBMISSION_ID, msg.MESSAGE_NAME, msg.DESCRIPTION
      FROM (
          SELECT f.MILL_REPORT_SUBMISSION_ID, f.ISP_MILL_REPORT_MESSAGE_ID, f.MILL_REPORT_FLAG_ID,
              1 AS FLAG_GROUP
          FROM THE.MILL_REPORT_FLAG f
          WHERE f.MILL_REPORT_SUBMISSION_ID IN (:submissionIds)
          UNION ALL
          SELECT ld.MILL_REPORT_SUBMISSION_ID, f.ISP_MILL_REPORT_MESSAGE_ID, f.MILL_REPORT_FLAG_ID,
              2 AS FLAG_GROUP
          FROM THE.MILL_REPORT_FLAG f
          JOIN THE.MILL_REPORT_LUMBER_DETAIL ld
              ON ld.MILL_REPORT_LUMBER_DETAIL_ID = f.MILL_REPORT_LUMBER_DETAIL_ID
          WHERE ld.MILL_REPORT_SUBMISSION_ID IN (:submissionIds) AND ld.OVERRIDE_IND <> 'Y'
          UNION ALL
          SELECT cd.MILL_REPORT_SUBMISSION_ID, f.ISP_MILL_REPORT_MESSAGE_ID, f.MILL_REPORT_FLAG_ID,
              3 AS FLAG_GROUP
          FROM THE.MILL_REPORT_FLAG f
          JOIN THE.MILL_REPORT_CHIP_DETAIL cd
              ON cd.MILL_REPORT_CHIP_DETAIL_ID = f.MILL_REPORT_CHIP_DETAIL_ID
          WHERE cd.MILL_REPORT_SUBMISSION_ID IN (:submissionIds) AND cd.OVERRIDE_IND <> 'Y'
      ) flags
      JOIN THE.ISP_MILL_REPORT_MESSAGE msg
          ON msg.ISP_MILL_REPORT_MESSAGE_ID = flags.ISP_MILL_REPORT_MESSAGE_ID
      ORDER BY flags.MILL_REPORT_SUBMISSION_ID, flags.FLAG_GROUP, msg.DESCRIPTION,
          flags.MILL_REPORT_FLAG_ID
      """;

  private final NamedParameterJdbcTemplate jdbcTemplate;

  public SubmissionListRepository(NamedParameterJdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  public long countInbox(InboxFilters filters) {
    return count(inboxQuery(filters));
  }

  /** One page of the Inbox, with each row's flag messages. */
  public List<InboxSubmission> findInboxPage(
      InboxFilters filters, SortOrder sortOrder, int page, int size) {
    return withFlagMessages(
        findRows(
            INBOX_COLUMNS,
            inboxQuery(filters),
            inboxOrderBy(filters, sortOrder),
            page,
            size,
            SubmissionListRepository::mapInboxRow));
  }

  /** Every Inbox row matching the filters, with flag messages, for an export. */
  public List<InboxSubmission> findAllInbox(InboxFilters filters, SortOrder sortOrder) {
    return withFlagMessages(
        findAllRows(
            INBOX_COLUMNS,
            inboxQuery(filters),
            inboxOrderBy(filters, sortOrder),
            SubmissionListRepository::mapInboxRow));
  }

  public long countSearch(SearchFilters filters) {
    return count(searchQuery(filters));
  }

  public List<SearchSubmission> findSearchPage(
      SearchFilters filters, SortOrder sortOrder, int page, int size) {
    return findRows(
        SEARCH_COLUMNS,
        searchQuery(filters),
        " ORDER BY " + sortTerms(sortOrder, SEARCH_SORT_COLUMNS),
        page,
        size,
        SubmissionListRepository::mapSearchRow);
  }

  /** Every Search row matching the filters, for an export. */
  public List<SearchSubmission> findAllSearch(SearchFilters filters, SortOrder sortOrder) {
    return findAllRows(
        SEARCH_COLUMNS,
        searchQuery(filters),
        " ORDER BY " + sortTerms(sortOrder, SEARCH_SORT_COLUMNS),
        SubmissionListRepository::mapSearchRow);
  }

  /** Every submission status, including expired ones that older rows still hold. */
  public List<StatusCode> findSubmissionStatusCodes() {
    return jdbcTemplate.query(
        "SELECT ISP_SUBMISSION_STATUS_CODE, DESCRIPTION FROM THE.ISP_SUBMISSION_STATUS_CODE "
            + "ORDER BY DESCRIPTION, ISP_SUBMISSION_STATUS_CODE",
        (rs, rowNum) -> new StatusCode(rs.getString(1), rs.getString(2)));
  }

  /** Every report status, including expired ones that older rows still hold. */
  public List<StatusCode> findMillReportStatusCodes() {
    return jdbcTemplate.query(
        "SELECT ISP_MILL_REPORT_STATUS_CODE, DESCRIPTION FROM THE.ISP_MILL_REPORT_STATUS_CODE "
            + "ORDER BY DESCRIPTION, ISP_MILL_REPORT_STATUS_CODE",
        (rs, rowNum) -> new StatusCode(rs.getString(1), rs.getString(2)));
  }

  /** The FROM and WHERE clauses of a list and their bound values. */
  private record ListQuery(String fromAndWhere, MapSqlParameterSource parameters) {}

  private static ListQuery inboxQuery(InboxFilters filters) {
    // Staff rejection sets a submission's MILL_REPORT_ID to null. Outer joins keep those rows,
    // but only when the user asks for rejected submissions; any other status finds none of them.
    String join =
        REJECTED_SUBMISSION_STATUS.equals(filters.submissionStatusCode()) ? "LEFT JOIN" : "JOIN";
    StringBuilder sql =
        new StringBuilder(
            " FROM THE.MILL_REPORT_SUBMISSION mrs "
                + join
                + " THE.MILL_REPORT mr ON mr.MILL_REPORT_ID = mrs.MILL_REPORT_ID "
                + join
                + " THE.MILL m ON m.MILL_ID = mr.MILL_ID WHERE 1 = 1");
    MapSqlParameterSource parameters = new MapSqlParameterSource();
    addMillZoneAndMonthFilters(
        sql,
        parameters,
        filters.millIds(),
        filters.sellPriceZoneCodes(),
        filters.fromReportMonth(),
        filters.toReportMonth());
    if (StringUtils.hasText(filters.submissionStatusCode())) {
      sql.append(" AND mrs.ISP_SUBMISSION_STATUS_CODE = :submissionStatusCode");
      parameters.addValue("submissionStatusCode", filters.submissionStatusCode());
    }
    if (filters.submissionId() != null) {
      sql.append(" AND mrs.SUBMISSION_ID = :submissionId");
      parameters.addValue("submissionId", filters.submissionId());
    }
    return new ListQuery(sql.toString(), parameters);
  }

  private static ListQuery searchQuery(SearchFilters filters) {
    StringBuilder sql =
        new StringBuilder(
            " FROM THE.MILL_REPORT_SUBMISSION mrs"
                + " JOIN THE.MILL_REPORT mr ON mr.MILL_REPORT_ID = mrs.MILL_REPORT_ID"
                + " JOIN THE.MILL m ON m.MILL_ID = mr.MILL_ID WHERE 1 = 1");
    MapSqlParameterSource parameters = new MapSqlParameterSource();
    addMillZoneAndMonthFilters(
        sql,
        parameters,
        filters.millIds(),
        filters.sellPriceZoneCodes(),
        filters.fromReportMonth(),
        filters.toReportMonth());
    if (StringUtils.hasText(filters.millReportStatusCode())) {
      sql.append(" AND mr.ISP_MILL_REPORT_STATUS_CODE = :millReportStatusCode");
      parameters.addValue("millReportStatusCode", filters.millReportStatusCode());
    }
    return new ListQuery(sql.toString(), parameters);
  }

  private static void addMillZoneAndMonthFilters(
      StringBuilder sql,
      MapSqlParameterSource parameters,
      List<Long> millIds,
      List<String> sellPriceZoneCodes,
      YearMonth fromReportMonth,
      YearMonth toReportMonth) {
    if (!CollectionUtils.isEmpty(millIds)) {
      sql.append(" AND m.MILL_ID IN (:millIds)");
      parameters.addValue("millIds", millIds);
    }
    if (!CollectionUtils.isEmpty(sellPriceZoneCodes)) {
      sql.append(" AND m.ISP_SELL_PRICE_ZONE_CODE IN (:sellPriceZoneCodes)");
      parameters.addValue("sellPriceZoneCodes", sellPriceZoneCodes);
    }
    if (fromReportMonth != null) {
      sql.append(" AND mr.REPORT_YEAR * 100 + mr.REPORT_MONTH >= :fromYearMonth");
      parameters.addValue("fromYearMonth", yearMonthNumber(fromReportMonth));
    }
    if (toReportMonth != null) {
      sql.append(" AND mr.REPORT_YEAR * 100 + mr.REPORT_MONTH <= :toYearMonth");
      parameters.addValue("toYearMonth", yearMonthNumber(toReportMonth));
    }
  }

  private static int yearMonthNumber(YearMonth month) {
    return month.getYear() * 100 + month.getMonthValue();
  }

  private long count(ListQuery query) {
    Long total =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*)" + query.fromAndWhere(), query.parameters(), Long.class);
    return total == null ? 0 : total;
  }

  private <T> List<T> findRows(
      String columns,
      ListQuery query,
      String orderBy,
      int page,
      int size,
      RowMapper<T> rowMapper) {
    MapSqlParameterSource parameters =
        new MapSqlParameterSource(query.parameters().getValues())
            .addValue("offset", (long) page * size)
            .addValue("pageSize", size);
    return jdbcTemplate.query(
        "SELECT "
            + columns
            + query.fromAndWhere()
            + orderBy
            + " OFFSET :offset ROWS FETCH NEXT :pageSize ROWS ONLY",
        parameters,
        rowMapper);
  }

  private <T> List<T> findAllRows(
      String columns,
      ListQuery query,
      String orderBy,
      RowMapper<T> rowMapper) {
    return jdbcTemplate.query(
        "SELECT " + columns + query.fromAndWhere() + orderBy, query.parameters(), rowMapper);
  }

  /** Detached rejections still have contact and tracking fields, so NULLS LAST alone is insufficient. */
  private static String inboxOrderBy(InboxFilters filters, SortOrder sortOrder) {
    String attachedFirst =
        REJECTED_SUBMISSION_STATUS.equals(filters.submissionStatusCode())
            ? "CASE WHEN mrs.MILL_REPORT_ID IS NULL THEN 1 ELSE 0 END, "
            : "";
    return " ORDER BY " + attachedFirst + sortTerms(sortOrder, INBOX_SORT_COLUMNS);
  }

  /** Only the list's own column names reach the SQL. */
  private static String sortTerms(SortOrder sortOrder, Map<String, List<String>> sortColumns) {
    if (sortOrder == null) {
      return DEFAULT_ORDER + ", " + TIEBREAKER;
    }
    sortOrder.requireAllowed(sortColumns.keySet());
    List<String> columns = sortColumns.get(sortOrder.field());
    String direction = sortOrder.descending() ? " DESC NULLS LAST" : " ASC NULLS LAST";
    return columns.stream().map(column -> column + direction).collect(Collectors.joining(", "))
        + ", "
        + TIEBREAKER;
  }

  private List<InboxSubmission> withFlagMessages(List<InboxSubmission> rows) {
    if (rows.isEmpty()) {
      return rows;
    }
    Map<Long, List<OpenFlag>> flagsBySubmission =
        findOpenFlags(rows.stream().map(InboxSubmission::millReportSubmissionId).toList());
    return rows.stream()
        .map(
            row ->
                row.withFlagMessages(
                    flagsBySubmission.getOrDefault(row.millReportSubmissionId(), List.of()).stream()
                        .map(OpenFlag::description)
                        .toList()))
        .toList();
  }

  /**
   * A flag stored for a submission or for one of its lines that is not overridden.
   *
   * @param messageName the kind of problem, the same as the code of the finding that raised it
   * @param description what staff read
   */
  public record OpenFlag(String messageName, String description) {}

  /**
   * The open flags stored for the submissions, by submission. A submission without open flags has
   * no entry.
   */
  public Map<Long, List<OpenFlag>> findOpenFlags(List<Long> submissionIds) {
    Map<Long, List<OpenFlag>> flagsBySubmission = new HashMap<>();
    for (int start = 0; start < submissionIds.size(); start += MAX_IN_LIST_SIZE) {
      List<Long> chunk =
          submissionIds.subList(start, Math.min(start + MAX_IN_LIST_SIZE, submissionIds.size()));
      jdbcTemplate.query(
          FLAG_MESSAGES_SQL,
          Map.of("submissionIds", chunk),
          (ResultSet rs) -> {
            flagsBySubmission
                .computeIfAbsent(rs.getLong(1), id -> new ArrayList<>())
                .add(new OpenFlag(rs.getString(2), rs.getString(3)));
          });
    }
    return flagsBySubmission;
  }

  private static InboxSubmission mapInboxRow(ResultSet rs, int rowNum) throws SQLException {
    Long submissionId = nullableLong(rs, "SUBMISSION_ID");
    return new InboxSubmission(
        rs.getLong("MILL_REPORT_SUBMISSION_ID"),
        nullableLong(rs, "MILL_REPORT_ID"),
        submissionId,
        SubmissionSource.fromSubmissionId(submissionId),
        rs.getString("ISP_SUBMISSION_STATUS_CODE"),
        rs.getInt("REVISION_COUNT"),
        reportMonth(rs),
        nullableLong(rs, "MILL_NUMBER"),
        rs.getString("MILL_NAME"),
        rs.getString("ISP_SELL_PRICE_ZONE_CODE"),
        rs.getString("CONTACT_NAME"),
        rs.getString("CONTACT_PHONE_NUMBER"),
        List.of());
  }

  private static SearchSubmission mapSearchRow(ResultSet rs, int rowNum) throws SQLException {
    Long submissionId = nullableLong(rs, "SUBMISSION_ID");
    return new SearchSubmission(
        rs.getLong("MILL_REPORT_SUBMISSION_ID"),
        rs.getLong("MILL_REPORT_ID"),
        submissionId,
        SubmissionSource.fromSubmissionId(submissionId),
        rs.getString("ISP_MILL_REPORT_STATUS_CODE"),
        reportMonth(rs),
        rs.getLong("MILL_NUMBER"),
        rs.getString("MILL_NAME"),
        rs.getString("ISP_SELL_PRICE_ZONE_CODE"),
        rs.getString("CONTACT_NAME"),
        rs.getString("CONTACT_PHONE_NUMBER"),
        rs.getString("UPDATE_USERID"));
  }

  private static YearMonth reportMonth(ResultSet rs) throws SQLException {
    Long year = nullableLong(rs, "REPORT_YEAR");
    return year == null ? null : YearMonth.of(year.intValue(), rs.getInt("REPORT_MONTH"));
  }

  static Long nullableLong(ResultSet rs, String column) throws SQLException {
    long value = rs.getLong(column);
    return rs.wasNull() ? null : value;
  }

  private static Map<String, List<String>> withCommonSortColumns(
      Map<String, List<String>> listSortColumns) {
    Map<String, List<String>> columns = new HashMap<>(COMMON_SORT_COLUMNS);
    columns.putAll(listSortColumns);
    return Map.copyOf(columns);
  }
}
