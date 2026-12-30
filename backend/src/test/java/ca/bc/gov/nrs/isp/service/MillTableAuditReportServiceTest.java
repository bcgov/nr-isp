package ca.bc.gov.nrs.isp.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.isp.dto.IspSellPriceZoneCode;
import ca.bc.gov.nrs.isp.dto.Mill;
import ca.bc.gov.nrs.isp.dto.MillTableAuditFilters;
import ca.bc.gov.nrs.isp.exception.NoReportRowsException;
import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import ca.bc.gov.nrs.isp.reporting.GeneratedReport;
import ca.bc.gov.nrs.isp.reporting.ReportFormat;
import ca.bc.gov.nrs.isp.reporting.ReportProcedureStub;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.repository.SellPriceZoneCodeRepository;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.h2.tools.SimpleResultSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * R10 from its filters to the finished file. {@link ReportProcedureStub} takes the place of the
 * Oracle procedure, so its SQL is not covered here.
 */
class MillTableAuditReportServiceTest {

  private static final YearMonth JANUARY = YearMonth.of(2024, 1);
  private static final YearMonth MARCH = YearMonth.of(2024, 3);
  private static final MillTableAuditFilters ONE_MILL =
      new MillTableAuditFilters(List.of(50L), null, JANUARY, MARCH);

  /** Markup, a formula and letters outside Latin-1, which must all come through as they are. */
  private static final String AWKWARD_NAME = "=Smith & Sons <Coast> Xʷməθkʷəy̓əm";

  private final MillRepository millRepository = mock(MillRepository.class);
  private final SellPriceZoneCodeRepository zoneRepository =
      mock(SellPriceZoneCodeRepository.class);
  private ReportProcedureStub procedure;
  private MillTableAuditReportService service;

  @BeforeEach
  void setUp() throws SQLException {
    when(millRepository.findAll())
        .thenReturn(
            List.of(mill(50, 1001, "Smith & Sons <Coast>"), mill(100, 7, "=Alpha Sawmill")));
    when(zoneRepository.findAll())
        .thenReturn(List.of(zone("01", "Coast & Islands"), zone("02", "=Interior <North>")));
    procedure = new ReportProcedureStub();
    service =
        new MillTableAuditReportService(
            new ReportMillOrZoneSelection(millRepository, zoneRepository),
            procedure.renderer(Duration.ofMinutes(1)));
  }

  private static Mill mill(long millId, long millNumber, String millName) {
    return new Mill(
        millId, millNumber, millName, "01", null, null, null, null, null, 1, null, null, null,
        null);
  }

  private static IspSellPriceZoneCode zone(String code, String description) {
    return new IspSellPriceZoneCode(code, description, null, null, null);
  }

  private static SimpleResultSet noRows() {
    SimpleResultSet rows = new SimpleResultSet();
    rows.addColumn("MILL_NUMBER", Types.DECIMAL, 10, 0);
    rows.addColumn("EFFECTIVE_DATE", Types.TIMESTAMP, 0, 0);
    rows.addColumn("EXPIRY_DATE", Types.TIMESTAMP, 0, 0);
    rows.addColumn("ACTION", Types.VARCHAR, 10, 0);
    rows.addColumn("COMMENTS", Types.VARCHAR, 4000, 0);
    rows.addColumn("AUDIT_DATE", Types.TIMESTAMP, 0, 0);
    rows.addColumn("USER_ID", Types.VARCHAR, 30, 0);
    rows.addColumn("NEW_VALUE", Types.VARCHAR, 100, 0);
    rows.addColumn("OLD_VALUE", Types.VARCHAR, 100, 0);
    return rows;
  }

  /** A mill's first row, with no previous name or comment, and a later change of its name. */
  private static SimpleResultSet twoRows() {
    SimpleResultSet rows = noRows();
    rows.addRow(
        1001, at("2020-01-01T00:00:00"), at("9999-12-31T00:00:00"), "INSERT", null,
        at("2024-01-15T09:30:05"), "IDIR\\JSMITH", "First Name Sawmill", null);
    rows.addRow(
        1001, at("2020-01-01T00:00:00"), at("2025-06-30T00:00:00"), "UPDATE",
        "=Sold & renamed <2024>", at("2024-02-20T14:05:59"), "IDIR\\APPROVER", AWKWARD_NAME,
        "First Name Sawmill");
    return rows;
  }

  private static SimpleResultSet oneRowNamed(String millName) {
    SimpleResultSet rows = noRows();
    rows.addRow(
        1001, at("2020-01-01T00:00:00"), null, "INSERT", null, at("2024-01-15T09:30:05"),
        "IDIR\\JSMITH", millName, null);
    return rows;
  }

  private static Timestamp at(String dateTime) {
    return Timestamp.valueOf(LocalDateTime.parse(dateTime));
  }

  private GeneratedReport generate(MillTableAuditFilters filters, ReportFormat format) {
    return service.generate(filters, format, "JSMITH");
  }

  static Stream<Arguments> refusedFilters() {
    List<Long> mills = List.of(50L);
    List<String> zones = List.of("01");
    YearMonth nextYear = YearMonth.of(Year.now().getValue() + 1, 1);
    List<Long> tooManyMills = LongStream.range(1_000_000, 1_000_188).boxed().toList();
    return Stream.of(
        Arguments.of(
            new MillTableAuditFilters(mills, null, null, MARCH),
            "Choose a From month and a To month."),
        Arguments.of(
            new MillTableAuditFilters(mills, null, JANUARY, null),
            "Choose a From month and a To month."),
        Arguments.of(
            new MillTableAuditFilters(mills, null, MARCH, JANUARY),
            "The From month cannot be after the To month."),
        Arguments.of(
            new MillTableAuditFilters(mills, null, YearMonth.of(1989, 12), MARCH),
            "Audit months cannot be earlier than 1990."),
        Arguments.of(
            new MillTableAuditFilters(mills, null, JANUARY, nextYear),
            "Audit months cannot be later than " + Year.now() + "."),
        Arguments.of(
            new MillTableAuditFilters(null, List.of(), JANUARY, MARCH),
            "Choose mills or zones, but not both."),
        Arguments.of(
            new MillTableAuditFilters(mills, zones, JANUARY, MARCH),
            "Choose mills or zones, but not both."),
        Arguments.of(
            new MillTableAuditFilters(tooManyMills, null, JANUARY, MARCH),
            "Too many mills for one report. Choose fewer mills, or choose zones instead."));
  }

  @ParameterizedTest
  @MethodSource("refusedFilters")
  void filtersThatMakeNoSenseAreRefusedBeforeTheDatabaseIsAsked(
      MillTableAuditFilters filters, String message) throws SQLException {
    assertThatThrownBy(() -> generate(filters, ReportFormat.PDF))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage(message);
    verify(procedure.dataSource, never()).getConnection();
  }

  /**
   * Values a request can hold but the page never offers. The procedure reads an empty list and the
   * word "all" as no restriction, so either would report on every mill.
   */
  static Stream<MillTableAuditFilters> millsAndZonesThatDoNotExist() {
    return Stream.of(
        millsAndZones(List.of(50L, 51L), null),
        millsAndZones(Collections.singletonList(null), null),
        millsAndZones(null, List.of("")),
        millsAndZones(null, Collections.singletonList(null)),
        millsAndZones(null, List.of("all")),
        millsAndZones(null, List.of("01,02")),
        millsAndZones(null, List.of("01", "99")));
  }

  private static MillTableAuditFilters millsAndZones(List<Long> millIds, List<String> zoneCodes) {
    return new MillTableAuditFilters(millIds, zoneCodes, JANUARY, MARCH);
  }

  @ParameterizedTest
  @MethodSource("millsAndZonesThatDoNotExist")
  void aMillOrZoneThatDoesNotExistIsRefusedBeforeTheProcedureIsCalled(
      MillTableAuditFilters filters) throws SQLException {
    assertThatThrownBy(() -> generate(filters, ReportFormat.CSV))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage("A mill or zone you chose does not exist. Reload the page and choose again.");
    verify(procedure.dataSource, never()).getConnection();
  }

  @Test
  void theProcedureGetsMillIdsAndMonthsAsBoundValues() throws SQLException {
    procedure.returns(twoRows());

    generate(
        new MillTableAuditFilters(List.of(50L, 100L, 50L), null, JANUARY, MARCH),
        ReportFormat.CSV);

    verify(procedure.connection)
        .prepareCall("{call THE.ISP_SP_RPT_10(?, ?, ?, ?, ?, ?, ?)}");
    verify(procedure.statement).registerOutParameter(1, Types.REF_CURSOR);
    verify(procedure.statement).setString(2, "01");
    verify(procedure.statement).setString(3, "03");
    verify(procedure.statement).setString(4, "2024");
    verify(procedure.statement).setString(5, "2024");
    verify(procedure.statement).setString(6, "50,100");
    verify(procedure.statement).setNull(7, Types.VARCHAR);
  }

  @Test
  void theProcedureGetsZonesInPlaceOfMills() throws SQLException {
    procedure.returns(twoRows());

    String csv =
        text(
            generate(
                new MillTableAuditFilters(null, List.of("01", "02"), JANUARY, MARCH),
                ReportFormat.CSV));

    verify(procedure.statement).setNull(6, Types.VARCHAR);
    verify(procedure.statement).setString(7, "01,02");
    assertThat(csv)
        .contains("R10 - Zone Table Audit Report")
        .contains("Zone:")
        .contains("01 - Coast & Islands\n02 - =Interior <North>");
  }

  @Test
  void theHeadingNamesTheFirstFiveMillsAndCountsTheRest() throws SQLException {
    when(millRepository.findAll())
        .thenReturn(
            LongStream.rangeClosed(1, 8).mapToObj(n -> mill(n * 50, 9 - n, "Mill " + n)).toList());
    procedure.returns(twoRows());

    String csv =
        text(
            generate(
                new MillTableAuditFilters(
                    List.of(50L, 100L, 150L, 200L, 250L, 300L, 350L), null, JANUARY, MARCH),
                ReportFormat.CSV));

    assertThat(csv)
        .contains("2 - Mill 7\n3 - Mill 6\n4 - Mill 5\n5 - Mill 4\n6 - Mill 3\nand 2 more")
        .doesNotContain("Mill 8");
  }

  @ParameterizedTest
  @EnumSource(ReportFormat.class)
  void aReportWithNoRowsIsNotAnEmptyFile(ReportFormat format) throws SQLException {
    procedure.returns(noRows());

    assertThatThrownBy(() -> generate(ONE_MILL, format))
        .isInstanceOf(NoReportRowsException.class)
        .hasMessage("Nothing matches these filters, so there is no report.");
  }

  @Test
  void thePdfShowsTheHeadingAndEachChange() throws Exception {
    procedure.returns(twoRows());

    GeneratedReport report = generate(ONE_MILL, ReportFormat.PDF);

    assertThat(report.fileName()).matches("R10_\\d{8}-\\d{6}\\.pdf");
    assertThat(report.mediaType()).hasToString("application/pdf");
    try (PdfReader pdf = new PdfReader(report.content())) {
      assertThat(pdf.getNumberOfPages()).isEqualTo(1);
      assertThat(new PdfTextExtractor(pdf).getTextFromPage(1))
          .contains("R10 - Mill Table Audit Report")
          .contains("1001 - Smith & Sons <Coast>")
          .contains("January, 2024")
          .contains("March, 2024")
          .contains("JSMITH")
          .contains("2024-01-15 09.30.05")
          .contains("First Name Sawmill")
          .contains(AWKWARD_NAME)
          .contains("=Sold & renamed <2024>");
    }
  }

  @Test
  void aNameThePdfFontCannotPrintIsRefusedInPdfOnly() throws SQLException {
    procedure.returns(oneRowNamed("Mill \u6f22"));
    assertThatThrownBy(() -> generate(ONE_MILL, ReportFormat.PDF))
        .isInstanceOf(ValidationConstraintViolationException.class)
        .hasMessage(
            "The PDF font cannot display all characters in these results. Export as CSV instead.");

    procedure.returns(oneRowNamed("Mill \u6f22"));
    assertThat(text(generate(ONE_MILL, ReportFormat.CSV))).contains("Mill \u6f22");
  }

  @Test
  void theCsvHasOneHeadingAndNoCellASpreadsheetWouldRun() throws SQLException {
    procedure.returns(twoRows());

    GeneratedReport report = generate(ONE_MILL, ReportFormat.CSV);
    String csv = text(report);

    assertThat(report.fileName()).matches("R10_\\d{8}-\\d{6}\\.csv");
    assertThat(report.mediaType()).hasToString("text/csv");
    assertThat(csv)
        .containsOnlyOnce("R10 - Mill Table Audit Report")
        .doesNotContain("Page:")
        .contains("1001 - Smith & Sons <Coast>")
        .contains("'" + AWKWARD_NAME)
        .contains("'=Sold & renamed <2024>")
        .doesNotContain("null");
  }

  @Test
  void theWorkbookKeepsNumbersDatesAndTextAsWhatTheyAre() throws Exception {
    procedure.returns(twoRows());

    GeneratedReport report = generate(ONE_MILL, ReportFormat.XLSX);

    assertThat(report.fileName()).matches("R10_\\d{8}-\\d{6}\\.xlsx");
    try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(report.content()))) {
      assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
      Sheet sheet = workbook.getSheetAt(0);
      assertThat(valuesBeside(sheet, "Mill:"))
          .extracting(Cell::getStringCellValue)
          .containsExactly("1001 - Smith & Sons <Coast>");
      assertThat(valuesBeside(sheet, "Audit Date From:"))
          .extracting(Cell::getStringCellValue)
          .containsExactly("January, 2024");
      assertThat(valuesBeside(sheet, "User ID:"))
          .extracting(Cell::getStringCellValue)
          .containsExactly("JSMITH");
      assertThat(valuesBeside(sheet, "Mill Number:"))
          .extracting(Cell::getNumericCellValue)
          .containsExactly(1001.0, 1001.0);
      assertThat(valuesBeside(sheet, "New Value:"))
          .allMatch(cell -> cell.getCellType() == CellType.STRING)
          .extracting(Cell::getStringCellValue)
          .containsExactly("First Name Sawmill", AWKWARD_NAME);
      assertThat(valuesBeside(sheet, "Comment:"))
          .extracting(Cell::getStringCellValue)
          .containsExactly("", "=Sold & renamed <2024>");
      assertThat(valuesBeside(sheet, "Expiry Date:"))
          .allMatch(DateUtil::isCellDateFormatted)
          .extracting(Cell::getLocalDateTimeCellValue)
          .containsExactly(
              LocalDateTime.of(9999, 12, 31, 0, 0), LocalDateTime.of(2025, 6, 30, 0, 0));
      assertThat(valuesBeside(sheet, "Audit Date:"))
          .extracting(Cell::getLocalDateTimeCellValue)
          .containsExactly(
              LocalDateTime.of(2024, 1, 15, 9, 30, 5), LocalDateTime.of(2024, 2, 20, 14, 5, 59));
      assertThat(sheet)
          .allSatisfy(
              row ->
                  assertThat(row).noneMatch(cell -> cell.getCellType() == CellType.FORMULA));
    }
  }

  /** The cell to the right of each cell with this label, in sheet order. */
  private static List<Cell> valuesBeside(Sheet sheet, String label) {
    List<Cell> values = new ArrayList<>();
    for (Row row : sheet) {
      for (Cell cell : row) {
        if (cell.getCellType() == CellType.STRING && cell.getStringCellValue().equals(label)) {
          values.add(firstValueAfter(row, cell.getColumnIndex()));
        }
      }
    }
    return values;
  }

  private static Cell firstValueAfter(Row row, int labelColumn) {
    for (int column = labelColumn + 1; column < row.getLastCellNum(); column++) {
      Cell cell = row.getCell(column);
      if (cell != null && cell.getCellType() != CellType.BLANK) {
        return cell;
      }
    }
    return row.getCell(labelColumn + 1);
  }

  private static String text(GeneratedReport report) {
    return new String(report.content(), StandardCharsets.UTF_8);
  }
}
