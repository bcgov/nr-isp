package ca.bc.gov.nrs.isp.repository;

import static ca.bc.gov.nrs.isp.repository.OracleDates.localDate;
import static ca.bc.gov.nrs.isp.repository.OracleDates.timestamp;

import ca.bc.gov.nrs.isp.dto.Mill;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The {@code THE.MILL} table. The SQL names the schema so it does not depend on public synonyms
 * resolving to it. The {@code MILL_B_I_U} trigger writes {@code MILL_AUDIT} for inserts and
 * updates; {@link #insertDeleteAudit} writes it for deletes.
 */
@Repository
@Profile("oracle")
public class MillRepository {

  private static final String COLUMNS =
      "MILL_ID, MILL_NUMBER, MILL_NAME, ISP_SELL_PRICE_ZONE_CODE, CLIENT_NUMBER, CLIENT_LOCN_CODE, "
          + "EFFECTIVE_DATE, EXPIRY_DATE, COMMENTS, REVISION_COUNT, ENTRY_USERID, ENTRY_TIMESTAMP, "
          + "UPDATE_USERID, UPDATE_TIMESTAMP";

  private final NamedParameterJdbcTemplate jdbcTemplate;

  public MillRepository(NamedParameterJdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  public List<Mill> findAll() {
    return jdbcTemplate.query(
        "SELECT " + COLUMNS + " FROM THE.MILL ORDER BY MILL_NAME, MILL_NUMBER, EFFECTIVE_DATE",
        MillRepository::mapRow);
  }

  public Optional<Mill> findById(long millId) {
    return jdbcTemplate
        .query(
            "SELECT " + COLUMNS + " FROM THE.MILL WHERE MILL_ID = :millId",
            Map.of("millId", millId),
            MillRepository::mapRow)
        .stream()
        .findFirst();
  }

  /**
   * Makes mill changes take turns until the transaction ends. Call it before reading the versions a
   * change is checked against, so that read sees what the previous change left.
   *
   * <p>Locking the versions alone is not enough: a new mill number has none to lock, and a query
   * that waited for a lock can miss a version inserted while it waited. The mill with the lowest ID
   * stands in for the whole table, because locking the table would also hold up report submissions.
   * If that mill was deleted while this waited for it, nothing is locked yet, so the next lowest is
   * tried. An empty table has no mill to lock, so only the very first mills could be added at once.
   */
  public void lockMillChanges() {
    Long lowestMillId;
    do {
      lowestMillId =
          jdbcTemplate.queryForObject("SELECT MIN(MILL_ID) FROM THE.MILL", Map.of(), Long.class);
    } while (lowestMillId != null && lockById(lowestMillId).isEmpty());
  }

  /**
   * Every version of the mill number, earliest effective date first, locked until the transaction
   * ends so that no one else changes them meanwhile.
   */
  public List<Mill> lockVersionsOfMillNumber(long millNumber) {
    return jdbcTemplate.query(
        "SELECT "
            + COLUMNS
            + " FROM THE.MILL WHERE MILL_NUMBER = :millNumber ORDER BY EFFECTIVE_DATE FOR UPDATE",
        Map.of("millNumber", millNumber),
        MillRepository::mapRow);
  }

  /**
   * A new {@code MILL_ID}: the next {@code MILL_SEQ} value times 50. Other writers of this table
   * allocate IDs in blocks of 50, taking sequence value n for IDs n×50 to n×50+49, so IDs up to
   * about 50 times the sequence's current value are already in use or were used by rows since
   * deleted. A bare {@code NEXTVAL} lands inside one of those old blocks: it fails on the primary
   * key, or silently reuses a deleted mill's ID and its {@code MILL_AUDIT} history. The start of a
   * block no other writer was given is always free.
   */
  public long nextMillId() {
    return jdbcTemplate.queryForObject(
        "SELECT THE.MILL_SEQ.NEXTVAL * 50 FROM DUAL", Map.of(), Long.class);
  }

  /** Inserts a mill at revision 1 with both audit timestamps set to now. */
  public void insert(Mill mill) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL ("
            + COLUMNS
            + ") VALUES (:millId, :millNumber, :millName, :ispSellPriceZoneCode, :clientNumber, "
            + ":clientLocnCode, :effectiveDate, :expiryDate, :comments, 1, :userId, "
            + "CURRENT_TIMESTAMP, :userId, CURRENT_TIMESTAMP)",
        parameters(mill));
  }

  /**
   * Updates one mill version, provided it is still at {@code expectedRevisionCount}, and increments
   * its revision count. Returns 0 when another change got there first or the row is gone. The mill
   * number and the entry audit columns never change.
   */
  public int updateIfRevisionMatches(Mill mill, int expectedRevisionCount) {
    return jdbcTemplate.update(
        "UPDATE THE.MILL SET MILL_NAME = :millName, "
            + "ISP_SELL_PRICE_ZONE_CODE = :ispSellPriceZoneCode, CLIENT_NUMBER = :clientNumber, "
            + "CLIENT_LOCN_CODE = :clientLocnCode, EFFECTIVE_DATE = :effectiveDate, "
            + "EXPIRY_DATE = :expiryDate, COMMENTS = :comments, "
            + "REVISION_COUNT = REVISION_COUNT + 1, UPDATE_USERID = :userId, "
            + "UPDATE_TIMESTAMP = CURRENT_TIMESTAMP "
            + "WHERE MILL_ID = :millId AND REVISION_COUNT = :expectedRevisionCount",
        parameters(mill).addValue("expectedRevisionCount", expectedRevisionCount));
  }

  /**
   * The mill with this ID, locked until the transaction ends so no one else changes it meanwhile.
   */
  public Optional<Mill> lockById(long millId) {
    return jdbcTemplate
        .query(
            "SELECT " + COLUMNS + " FROM THE.MILL WHERE MILL_ID = :millId FOR UPDATE",
            Map.of("millId", millId),
            MillRepository::mapRow)
        .stream()
        .findFirst();
  }

  /**
   * Records the deletion of a mill in {@code MILL_AUDIT}, which the {@code MILL_B_I_U} trigger
   * covers only for inserts and updates. Call it just before deleting the row, in the same
   * transaction, so a delete the database refuses leaves no audit row behind.
   *
   * <p>The row is a snapshot of the mill being deleted, with the time of the deletion in {@code
   * ENTRY_TIMESTAMP} and the deleting user's audit id in {@code UPDATE_USERID}. That is the shape
   * of the {@code DELETE} rows already in the table, so readers such as report R10 treat every
   * deletion alike. {@code MAUD_SEQ} is used as it is, as the trigger uses it: no writer allocates
   * audit IDs in blocks.
   */
  public void insertDeleteAudit(long millId, String auditUserId) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL_AUDIT (MILL_AUDIT_ID, AUDIT_ACTION, MILL_ID, MILL_NUMBER, MILL_NAME, "
            + "ISP_SELL_PRICE_ZONE_CODE, CLIENT_NUMBER, CLIENT_LOCN_CODE, EFFECTIVE_DATE, "
            + "EXPIRY_DATE, COMMENTS, REVISION_COUNT, ENTRY_USERID, ENTRY_TIMESTAMP, "
            + "UPDATE_USERID, UPDATE_TIMESTAMP) "
            + "SELECT THE.MAUD_SEQ.NEXTVAL, 'DELETE', MILL_ID, MILL_NUMBER, MILL_NAME, "
            + "ISP_SELL_PRICE_ZONE_CODE, CLIENT_NUMBER, CLIENT_LOCN_CODE, EFFECTIVE_DATE, "
            + "EXPIRY_DATE, COMMENTS, REVISION_COUNT, ENTRY_USERID, CURRENT_TIMESTAMP, "
            + ":auditUserId, UPDATE_TIMESTAMP FROM THE.MILL WHERE MILL_ID = :millId",
        Map.of("millId", millId, "auditUserId", auditUserId));
  }

  public int deleteById(long millId) {
    return jdbcTemplate.update(
        "DELETE FROM THE.MILL WHERE MILL_ID = :millId", Map.of("millId", millId));
  }

  private static MapSqlParameterSource parameters(Mill mill) {
    return new MapSqlParameterSource()
        .addValue("millId", mill.millId())
        .addValue("millNumber", mill.millNumber())
        .addValue("millName", mill.millName())
        .addValue("ispSellPriceZoneCode", mill.ispSellPriceZoneCode())
        .addValue("clientNumber", mill.clientNumber())
        .addValue("clientLocnCode", mill.clientLocnCode())
        .addValue("effectiveDate", mill.effectiveDate())
        .addValue("expiryDate", mill.expiryDate())
        .addValue("comments", mill.comments())
        .addValue("userId", mill.updateUserid());
  }

  private static Mill mapRow(ResultSet rs, int rowNum) throws SQLException {
    return new Mill(
        rs.getLong("MILL_ID"),
        rs.getLong("MILL_NUMBER"),
        rs.getString("MILL_NAME"),
        rs.getString("ISP_SELL_PRICE_ZONE_CODE"),
        rs.getString("CLIENT_NUMBER"),
        rs.getString("CLIENT_LOCN_CODE"),
        localDate(rs, "EFFECTIVE_DATE"),
        localDate(rs, "EXPIRY_DATE"),
        rs.getString("COMMENTS"),
        rs.getInt("REVISION_COUNT"),
        rs.getString("ENTRY_USERID"),
        timestamp(rs, "ENTRY_TIMESTAMP"),
        rs.getString("UPDATE_USERID"),
        timestamp(rs, "UPDATE_TIMESTAMP"));
  }
}
