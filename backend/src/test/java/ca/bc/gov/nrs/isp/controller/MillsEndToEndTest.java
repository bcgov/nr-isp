package ca.bc.gov.nrs.isp.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.NewMill;
import ca.bc.gov.nrs.isp.security.IspRoles;
import ca.bc.gov.nrs.isp.service.MillService;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The oracle profile's wiring, from controller to SQL, against H2 in Oracle mode: the pattern
 * each ported page follows.
 *
 * H2 has no {@code MILL_B_I_U} trigger, so {@code MILL_AUDIT} here holds only the rows the
 * application writes itself. In Oracle the trigger adds one row for each insert and update.
 */
@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:mills-e2e;MODE=Oracle;DB_CLOSE_DELAY=-1",
      "spring.datasource.driver-class-name=org.h2.Driver",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "KEYSTORE_SECRET=unused",
      "spring.sql.init.mode=always",
      "spring.sql.init.schema-locations=classpath:db/isp-schema.sql"
    })
@AutoConfigureMockMvc
@ActiveProfiles({"test", "oracle"})
@DirtiesContext
class MillsEndToEndTest {

  private static final long MILL_NUMBER = 4200;

  @Autowired private MockMvc mvc;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private MillService millService;
  @Autowired private TransactionTemplate transactionTemplate;

  @BeforeEach
  void startEmpty() {
    jdbcTemplate.update("DELETE FROM THE.MILL_REPORT");
    jdbcTemplate.update("DELETE FROM THE.MILL_AUDIT");
    jdbcTemplate.update("DELETE FROM THE.MILL");
    jdbcTemplate.update("DELETE FROM CLIENT_LOCATION");
    jdbcTemplate.update("DELETE FROM ISP_SELL_PRICE_ZONE_CODE");
    jdbcTemplate.update(
        "INSERT INTO ISP_SELL_PRICE_ZONE_CODE VALUES ('01', 'Zone', DATE '2000-01-01', "
            + "DATE '9999-12-31', DATE '2000-01-01')");
    jdbcTemplate.update("INSERT INTO CLIENT_LOCATION VALUES ('00012345', '01')");
    jdbcTemplate.update("INSERT INTO CLIENT_LOCATION VALUES ('00067890', '02')");
  }

  private static JwtRequestPostProcessor admin() {
    return jwt()
        .jwt(token -> token.claim("idir_username", "JSMITH").claim("identity_provider", "idir"))
        .authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN));
  }

  private static String newMillNumbered(long millNumber) {
    return """
        {"millNumber": %d, "millName": "Mill", "ispSellPriceZoneCode": "01",
         "clientNumber": "00012345", "clientLocnCode": "01",
         "effectiveDate": "2025-01-01", "comments": "Ported"}
        """
        .formatted(millNumber);
  }

  private static String newMill(
      String millName, String clientNumber, String clientLocnCode, String effectiveDate) {
    return """
        {"millNumber": %d, "millName": "%s", "ispSellPriceZoneCode": "01",
         "clientNumber": "%s", "clientLocnCode": "%s", "effectiveDate": "%s", "comments": "Ported"}
        """
        .formatted(MILL_NUMBER, millName, clientNumber, clientLocnCode, effectiveDate);
  }

  private static String edit(Map<String, Object> mill, String millName, String expiryDate) {
    return """
        {"millName": "%s", "ispSellPriceZoneCode": "01", "clientNumber": "%s",
         "clientLocnCode": "%s", "effectiveDate": "%s", "expiryDate": "%s",
         "comments": "Edited", "revisionCount": %s}
        """
        .formatted(
            millName,
            mill.get("clientNumber"),
            mill.get("clientLocnCode"),
            mill.get("effectiveDate"),
            expiryDate,
            mill.get("revisionCount"));
  }

  private ResultActions createMill(String body) throws Exception {
    return mvc.perform(
        post("/api/mills").with(admin()).contentType(MediaType.APPLICATION_JSON).content(body));
  }

  private ResultActions addVersion(String body) throws Exception {
    return mvc.perform(
        post("/api/mills/" + MILL_NUMBER + "/versions")
            .with(admin())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions updateMill(Object millId, String body) throws Exception {
    return mvc.perform(
        put("/api/mills/" + millId)
            .with(admin())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static Map<String, Object> body(ResultActions result) throws Exception {
    return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$");
  }

  /** The audit actions recorded by the application for the mill, oldest first. */
  private List<String> auditActions(Object millId) {
    return jdbcTemplate.queryForList(
        "SELECT AUDIT_ACTION FROM THE.MILL_AUDIT WHERE MILL_ID = ? ORDER BY MILL_AUDIT_ID",
        String.class,
        millId);
  }

  @Test
  void createsEditsListsAndDeletesAMill() throws Exception {
    Map<String, Object> created =
        body(
            createMill(newMill("Ported Mill", "00012345", "01", "2020-01-01"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.expiryDate").value("9999-12-31"))
                .andExpect(jsonPath("$.revisionCount").value(1))
                .andExpect(jsonPath("$.entryUserid").value("IDIR\\JSMITH")));
    Object millId = created.get("millId");
    assertThat(((Number) millId).longValue() % 50).isZero();

    updateMill(millId, edit(created, "Renamed Mill", "9999-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.millName").value("Renamed Mill"))
        .andExpect(jsonPath("$.revisionCount").value(2));

    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].millName").value("Renamed Mill"))
        .andExpect(jsonPath("$[0].updateUserid").value("IDIR\\JSMITH"));

    // The trigger, absent here, records the insert and update; the application records nothing.
    assertThat(auditActions(millId)).isEmpty();
    mvc.perform(delete("/api/mills/" + millId + "?revisionCount=1").with(admin()))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("so it was not deleted")));
    assertThat(auditActions(millId)).isEmpty();
    mvc.perform(delete("/api/mills/" + millId + "?revisionCount=2").with(admin()))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$").isEmpty());
    assertThat(auditActions(millId)).containsExactly("DELETE");
  }

  @Test
  void listsAMillRecordedWithoutCommentsOrAZoneAndAsksForThemWhenItIsEdited() throws Exception {
    Object millId =
        body(createMill(newMill("Old Mill", "00012345", "01", "2020-01-01"))).get("millId");
    jdbcTemplate.update(
        "UPDATE THE.MILL SET COMMENTS = NULL, ISP_SELL_PRICE_ZONE_CODE = NULL WHERE MILL_ID = ?",
        millId);

    MvcResult listed =
        mvc.perform(get("/api/mills").with(admin()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].comments").value(nullValue()))
            .andExpect(jsonPath("$[0].ispSellPriceZoneCode").value(nullValue()))
            .andReturn();
    Map<String, Object> mill = JsonPath.read(listed.getResponse().getContentAsString(), "$[0]");
    String complete = edit(mill, "Old Mill Renamed", "9999-12-31");

    updateMill(millId, complete.replace("\"Edited\"", "null"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("comments: must not be blank"));
    updateMill(millId, complete.replace("\"01\", \"clientNumber\"", "null, \"clientNumber\""))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("ispSellPriceZoneCode: must not be blank"));
    updateMill(millId, complete)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.millName").value("Old Mill Renamed"))
        .andExpect(jsonPath("$.comments").value("Edited"))
        .andExpect(jsonPath("$.ispSellPriceZoneCode").value("01"));
  }

  @Test
  void keepsEachOwnerOfOneMillNumberOnItsOwnVersion() throws Exception {
    Map<String, Object> first =
        body(
            createMill(newMill("First Owner Mill", "00012345", "01", "2020-01-01"))
                .andExpect(status().isCreated()));
    Map<String, Object> firstExpired =
        body(
            updateMill(first.get("millId"), edit(first, "First Owner Mill", "2024-12-31"))
                .andExpect(status().isOk()));

    // Recording the new owner is a deliberate new version, not an edit of the mill number.
    createMill(newMill("Second Owner Mill", "00067890", "02", "2025-01-01"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("already exists")));
    Map<String, Object> second =
        body(
            addVersion(newMill("Second Owner Mill", "00067890", "02", "2025-01-01"))
                .andExpect(status().isCreated()));
    assertThat(second.get("millId")).isNotEqualTo(first.get("millId"));

    // Editing the new owner's version leaves the first owner's version as it was.
    updateMill(second.get("millId"), edit(second, "Second Owner Renamed", "9999-12-31"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].millId").value(first.get("millId")))
        .andExpect(jsonPath("$[0].millName").value("First Owner Mill"))
        .andExpect(jsonPath("$[0].clientNumber").value("00012345"))
        .andExpect(jsonPath("$[0].clientLocnCode").value("01"))
        .andExpect(jsonPath("$[0].expiryDate").value("2024-12-31"))
        .andExpect(jsonPath("$[0].revisionCount").value(firstExpired.get("revisionCount")))
        .andExpect(jsonPath("$[1].millId").value(second.get("millId")))
        .andExpect(jsonPath("$[1].millName").value("Second Owner Renamed"))
        .andExpect(jsonPath("$[1].clientNumber").value("00067890"))
        .andExpect(jsonPath("$[1].clientLocnCode").value("02"));
  }

  @Test
  void refusesTheNameOfAnotherMillNumberOnCreate() throws Exception {
    insertMill(7, 1);

    createMill(newMill("  another MILL ", "00012345", "01", "2025-01-01"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("A record with this mill name already exists."));
    mvc.perform(get("/api/mills").with(admin())).andExpect(jsonPath("$.length()").value(1));
  }

  @Test
  void refusesTheNameOfAnotherMillNumberOnEditAndOnNewVersions() throws Exception {
    insertMill(7, 1);
    Map<String, Object> first =
        body(createMill(newMill("First Mill", "00012345", "01", "2020-01-01")));
    Object millId = first.get("millId");

    updateMill(millId, edit(first, "ANOTHER MILL", "2024-12-31"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("A record with this mill name already exists."));
    updateMill(millId, edit(first, "First Mill", "2024-12-31")).andExpect(status().isOk());
    addVersion(newMill("Another Mill", "00067890", "02", "2025-01-01"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("A record with this mill name already exists."));
    addVersion(newMill("First Mill", "00067890", "02", "2025-01-01"))
        .andExpect(status().isCreated());
  }

  @Test
  void savesMillNamesWithoutSurroundingWhitespaceSoThatNoOtherMillCanRepeatThem() throws Exception {
    Map<String, Object> first =
        body(
            createMill(newMill("\\tAlder Mill\\t", "00012345", "01", "2020-01-01"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.millName").value("Alder Mill")));

    createMill(newMillNumbered(1).replace("\"Mill\"", "\"Alder Mill\""))
        .andExpect(status().isBadRequest())
        .andExpect(content().string("A record with this mill name already exists."));

    updateMill(first.get("millId"), edit(first, "\\tBirch Mill ", "9999-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.millName").value("Birch Mill"));
  }

  @Test
  void allowsAnUnrelatedEditWhenAnOldMillAlreadySharesItsName() throws Exception {
    insertMill(7, 1);
    insertMill(8, 2);
    MvcResult mills = mvc.perform(get("/api/mills").with(admin())).andReturn();
    Map<String, Object> existing = JsonPath.read(mills.getResponse().getContentAsString(), "$[0]");

    updateMill(existing.get("millId"), edit(existing, "Another Mill", "9999-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.comments").value("Edited"));
  }

  @Test
  void refusesVersionsOfOneMillNumberThatShareADay() throws Exception {
    Map<String, Object> first =
        body(
            createMill(newMill("First Owner Mill", "00012345", "01", "2020-01-01"))
                .andExpect(status().isCreated()));

    // The first version is open-ended, so a later one overlaps it until it is given an expiry.
    addVersion(newMill("Second Owner Mill", "00067890", "02", "2025-01-01"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("These dates overlap the version of mill")));
    updateMill(first.get("millId"), edit(first, "First Owner Mill", "2024-12-31"))
        .andExpect(status().isOk());

    // Both the effective and the expiry date are days the version is in effect.
    addVersion(newMill("Second Owner Mill", "00067890", "02", "2024-12-31"))
        .andExpect(status().isBadRequest());
    addVersion(newMill("Second Owner Mill", "00067890", "02", "2025-01-01"))
        .andExpect(status().isCreated());

    mvc.perform(get("/api/mills").with(admin())).andExpect(jsonPath("$.length()").value(2));
  }

  private static NewMill version(LocalDate effectiveDate, LocalDate expiryDate) {
    return new NewMill(
        MILL_NUMBER, "Mill", "01", "00012345", "01", effectiveDate, expiryDate, "Concurrent");
  }

  /**
   * Starts the second change while the first is uncommitted, checks that it waits, then commits the
   * first and returns the second's outcome.
   */
  private Future<Mill> runWhileUncommitted(Runnable firstChange, Callable<Mill> secondChange) {
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      return transactionTemplate.execute(
          status -> {
            firstChange.run();
            Future<Mill> second = executor.submit(secondChange);
            assertThatThrownBy(() -> second.get(300, TimeUnit.MILLISECONDS))
                .isInstanceOf(TimeoutException.class);
            return second;
          });
    }
  }

  private void insertMill(long millId, long millNumber) {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL VALUES (?, ?, 'Another Mill', NULL, '00012345', '01', "
            + "DATE '2020-01-01', DATE '9999-12-31', NULL, 1, 'SYSTEM', CURRENT_TIMESTAMP, "
            + "'SYSTEM', CURRENT_TIMESTAMP)",
        millId,
        millNumber);
  }

  /** A new number has no row of its own to lock. */
  @Test
  void addingOneNewMillNumberTwiceAtOnceCreatesItOnce() {
    insertMill(7, 1);

    Future<Mill> second =
        runWhileUncommitted(
            () -> millService.createMill(version(LocalDate.of(2020, 1, 1), null), "IDIR\\A"),
            () -> millService.createMill(version(LocalDate.of(2021, 1, 1), null), "IDIR\\B"));

    assertThatThrownBy(second::get).hasMessageContaining("already exists");
  }

  /** Mill changes lock the lowest mill, which may be deleted while they wait for it. */
  @Test
  void addingOneNewMillNumberTwiceCreatesItOnceWhenTheMillTheyWaitForIsDeleted() {
    insertMill(7, 1);
    insertMill(8, 2);
    CyclicBarrier bothCreated = new CyclicBarrier(2);

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      transactionTemplate.executeWithoutResult(
          status -> {
            millService.deleteMill(7, 1, "IDIR\\A");
            for (LocalDate effectiveDate :
                List.of(LocalDate.of(2020, 1, 1), LocalDate.of(2021, 1, 1))) {
              Future<Mill> create =
                  executor.submit(
                      () -> createAndHoldCommit(version(effectiveDate, null), bothCreated));
              assertThatThrownBy(() -> create.get(300, TimeUnit.MILLISECONDS))
                  .isInstanceOf(TimeoutException.class);
            }
          });
    }

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM THE.MILL WHERE MILL_NUMBER = ?", Integer.class, MILL_NUMBER))
        .isEqualTo(1);
  }

  /** Commits once the other thread has created its mill too, or is held up for 300 ms. */
  private Mill createAndHoldCommit(NewMill newMill, CyclicBarrier bothCreated) {
    return transactionTemplate.execute(
        status -> {
          Mill created = millService.createMill(newMill, "IDIR\\A");
          try {
            bothCreated.await(300, TimeUnit.MILLISECONDS);
          } catch (InterruptedException | BrokenBarrierException | TimeoutException heldUp) {
            // The other thread is waiting for this one to commit, as it should.
          }
          return created;
        });
  }

  /** The second change must see the version the first added while the second was waiting. */
  @Test
  void addingOverlappingVersionsAtOnceKeepsOnlyTheFirst() {
    insertMill(7, 1);
    millService.createMill(
        version(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31)), "IDIR\\A");

    Future<Mill> second =
        runWhileUncommitted(
            () -> millService.addMillVersion(version(LocalDate.of(2021, 1, 1), null), "IDIR\\A"),
            () -> millService.addMillVersion(version(LocalDate.of(2022, 1, 1), null), "IDIR\\B"));

    assertThatThrownBy(second::get).hasMessageContaining("These dates overlap");
  }

  @ParameterizedTest
  @ValueSource(longs = {-1, 10000})
  void refusesANewMillNumberThatNoReportCanUse(long millNumber) throws Exception {
    createMill(newMillNumbered(millNumber))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string("Mill number must be from 0 to 9999, the numbers a mill report can use."));
  }

  @ParameterizedTest
  @ValueSource(longs = {0, 9999})
  void addsANewMillNumberThatReportsCanUse(long millNumber) throws Exception {
    createMill(newMillNumbered(millNumber)).andExpect(status().isCreated());
  }

  @Test
  void addsAVersionOfAMillAlreadyRecordedUnderALargerNumber() throws Exception {
    insertMill(7, 10000);
    jdbcTemplate.update("UPDATE THE.MILL SET EXPIRY_DATE = DATE '2024-12-31'");

    mvc.perform(
            post("/api/mills/10000/versions")
                .with(admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content(newMillNumbered(10000)))
        .andExpect(status().isCreated());
  }

  @Test
  void refusesAnEditMadeFromAnOutdatedRevision() throws Exception {
    Map<String, Object> created =
        body(
            createMill(newMill("Ported Mill", "00012345", "01", "2020-01-01"))
                .andExpect(status().isCreated()));
    Object millId = created.get("millId");
    updateMill(millId, edit(created, "First Edit", "9999-12-31")).andExpect(status().isOk());

    updateMill(millId, edit(created, "Stale Edit", "9999-12-31"))
        .andExpect(status().isConflict())
        .andExpect(
            content().string(containsString("was changed by IDIR\\JSMITH after you opened it")));

    mvc.perform(get("/api/mills").with(admin()))
        .andExpect(jsonPath("$[0].millName").value("First Edit"))
        .andExpect(jsonPath("$[0].revisionCount").value(2));
  }

  @Test
  void recordsTheSignedInUsersAuditIdOnEveryWrite() throws Exception {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL VALUES (7, 4200, 'First Owner Mill', NULL, '00012345', '01', "
            + "DATE '2020-01-01', DATE '2024-12-31', NULL, 1, 'SYSTEM', CURRENT_TIMESTAMP, "
            + "'SYSTEM', CURRENT_TIMESTAMP)");

    createMill(
            """
            {"millNumber": 4300, "millName": "Other Mill", "ispSellPriceZoneCode": "01",
             "clientNumber": "00012345", "clientLocnCode": "01",
             "effectiveDate": "2020-01-01", "comments": "Ported"}
            """)
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.entryUserid").value("IDIR\\JSMITH"))
        .andExpect(jsonPath("$.updateUserid").value("IDIR\\JSMITH"));

    addVersion(newMill("Second Owner Mill", "00067890", "02", "2025-01-01"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.entryUserid").value("IDIR\\JSMITH"))
        .andExpect(jsonPath("$.updateUserid").value("IDIR\\JSMITH"));

    updateMill(
            7,
            """
            {"millName": "First Owner Renamed", "ispSellPriceZoneCode": "01",
             "clientNumber": "00012345", "clientLocnCode": "01", "effectiveDate": "2020-01-01",
             "expiryDate": "2024-12-31", "comments": "Renamed", "revisionCount": 1}
            """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.entryUserid").value("SYSTEM"))
        .andExpect(jsonPath("$.updateUserid").value("IDIR\\JSMITH"));

    mvc.perform(delete("/api/mills/7?revisionCount=2").with(admin()))
        .andExpect(status().isNoContent());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT AUDIT_ACTION, ENTRY_USERID, UPDATE_USERID FROM THE.MILL_AUDIT "
                    + "WHERE MILL_ID = 7"))
        .containsEntry("AUDIT_ACTION", "DELETE")
        .containsEntry("ENTRY_USERID", "SYSTEM")
        .containsEntry("UPDATE_USERID", "IDIR\\JSMITH");
  }

  @Test
  void keepsAMillThatHasReportsAndRecordsNoDeletion() throws Exception {
    jdbcTemplate.update(
        "INSERT INTO THE.MILL VALUES (7, 4200, 'Reported Mill', NULL, '00012345', '01', "
            + "DATE '2020-01-01', DATE '9999-12-31', NULL, 1, 'SYSTEM', CURRENT_TIMESTAMP, "
            + "'SYSTEM', CURRENT_TIMESTAMP)");
    jdbcTemplate.update("INSERT INTO THE.MILL_REPORT VALUES (1, 7, 'PRO', 2024, 1, 1)");

    mvc.perform(delete("/api/mills/7?revisionCount=1").with(admin()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("MREP_MILL_FK")));

    mvc.perform(get("/api/mills").with(admin())).andExpect(jsonPath("$[0].millId").value(7));
    assertThat(auditActions(7)).isEmpty();
  }
}
