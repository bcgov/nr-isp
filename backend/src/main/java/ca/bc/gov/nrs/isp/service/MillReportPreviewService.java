package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.dto.MillReportPreview;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.ChipLine;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.DerivedChipValues;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.DerivedLumberValues;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.FiledMillReport;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.GroupTotals;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.LumberLine;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.ReportingMill;
import ca.bc.gov.nrs.isp.dto.MillReportPreview.Totals;
import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineFacts;
import ca.bc.gov.nrs.isp.millreportvalidation.ChipLineValidator;
import ca.bc.gov.nrs.isp.millreportvalidation.DerivedChipLine;
import ca.bc.gov.nrs.isp.millreportvalidation.DerivedLumberLine;
import ca.bc.gov.nrs.isp.millreportvalidation.DerivedLumberLine.LumberGroup;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberLineValidationResult;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberLineValidator;
import ca.bc.gov.nrs.isp.millreportvalidation.LumberReferenceFacts;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportHeaderValidator;
import ca.bc.gov.nrs.isp.millreportxml.MillReportXmlParseResult;
import ca.bc.gov.nrs.isp.millreportxml.SubmittedMillReport;
import ca.bc.gov.nrs.isp.repository.MillRepository;
import ca.bc.gov.nrs.isp.security.ClientScope;
import ca.bc.gov.nrs.isp.service.SubmissionMillResolution.Resolved;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Previews an uploaded mill report for a submitter: the rules a submission must pass, run on the
 * parsed file, with nothing saved.
 *
 * The checks run in this order, so that nothing about another client's mill is read before the
 * user's scope has been applied to it:
 *
 * 1. The header rules, which resolve the mill number within the user's clients for the report
 *    month (see {@link SubmissionMillResolver}).
 * 2. Only when the mill resolved, its reports already filed for the month.
 * 3. Only when the mill resolved and the month is open for a new report, the lumber and chip
 *    rules, with the zone of that mill version. Their reference data is the same for every
 *    client.
 *
 * Nothing here writes to the database, and a failed query reaches the caller as a system failure,
 * never as a finding.
 */
@Service
@Profile("oracle")
public class MillReportPreviewService {

  public static final String MILL_SELL_PRICE_ZONE_MISSING = "MILL_SELL_PRICE_ZONE_MISSING";

  private final SubmissionMillResolver submissionMillResolver;
  private final MillRepository millRepository;
  private final MillReportHeaderValidator millReportHeaderValidator;
  private final LumberLineValidator lumberLineValidator;
  private final ChipLineValidator chipLineValidator;
  private final LumberReferenceFacts lumberReferenceFacts;
  private final ChipLineFacts chipLineFacts;

  public MillReportPreviewService(
      SubmissionMillResolver submissionMillResolver,
      MillRepository millRepository,
      MillReportHeaderValidator millReportHeaderValidator,
      LumberLineValidator lumberLineValidator,
      ChipLineValidator chipLineValidator,
      LumberReferenceFacts lumberReferenceFacts,
      ChipLineFacts chipLineFacts) {
    this.submissionMillResolver = submissionMillResolver;
    this.millRepository = millRepository;
    this.millReportHeaderValidator = millReportHeaderValidator;
    this.lumberLineValidator = lumberLineValidator;
    this.chipLineValidator = chipLineValidator;
    this.lumberReferenceFacts = lumberReferenceFacts;
    this.chipLineFacts = chipLineFacts;
  }

  /**
   * Previews a parsed upload for the signed-in user.
   *
   * @param parseResult the parser's result for the uploaded file's original bytes
   * @param clientScope the forest clients the user may report for
   */
  public MillReportPreview previewUploadedMillReport(
      MillReportXmlParseResult parseResult, ClientScope clientScope) {
    Objects.requireNonNull(clientScope, "clientScope");
    if (!parseResult.isParsed()) {
      return MillReportPreview.fileNotRead(parseResult.errors());
    }
    return previewParsedMillReport(
        parseResult.submittedMillReport(),
        (millNumber, reportMonth) ->
            submissionMillResolver.resolveMillForReportMonth(millNumber, reportMonth, clientScope));
  }

  /**
   * Runs every rule on a parsed report with the given mill lookup. The preview passes the
   * resolver's preview lookup; the final save can pass its locked lookup and get the same
   * findings, including a month already reported under another version of the mill number.
   */
  MillReportPreview previewParsedMillReport(
      SubmittedMillReport report,
      BiFunction<Long, YearMonth, SubmissionMillResolution> millLookup) {
    SubmissionMillHeaderFacts headerFacts = new SubmissionMillHeaderFacts(millLookup);
    List<MillReportFinding> findings =
        new ArrayList<>(
            millReportHeaderValidator.validateUploadedReportHeader(report, headerFacts));
    Optional<Resolved> resolvedMill =
        headerFacts.resolution().filter(Resolved.class::isInstance).map(Resolved.class::cast);

    List<FiledMillReport> reportsAlreadyFiledForMonth =
        resolvedMill
            .map(
                mill -> millRepository.findReportsOfMillForMonth(mill.millId(), mill.reportMonth()))
            .orElse(List.of());

    LumberLineValidationResult lumberResult = null;
    List<DerivedChipLine> derivedChipLines = null;
    if (resolvedMill.isPresent() && monthIsOpenForANewReport(resolvedMill.get())) {
      String zone = resolvedMill.get().ispSellPriceZoneCode();
      Optional<MillReportFinding> missingZone = lumberCannotBeCheckedWithoutZone(report, zone);
      if (missingZone.isPresent()) {
        findings.add(missingZone.get());
      } else {
        lumberResult =
            lumberLineValidator.validateUploadedLumberLines(report, zone, lumberReferenceFacts);
        findings.addAll(lumberResult.findings());
      }
      derivedChipLines =
          chipLineValidator.deriveAndValidateUploadedChipLines(report, zone, chipLineFacts);
      derivedChipLines.forEach(line -> findings.addAll(line.findings()));
    }

    List<MillReportFinding> blockingErrors =
        findings.stream().filter(MillReportFinding::isBlockingError).toList();
    return new MillReportPreview(
        true,
        blockingErrors.isEmpty(),
        List.of(),
        report.reportYear(),
        report.reportMonth(),
        resolvedMill
            .map(
                mill ->
                    new ReportingMill(
                        mill.millNumber(),
                        mill.millName(),
                        mill.clientNumber(),
                        mill.clientLocnCode()))
            .orElse(null),
        resolvedMill.map(Resolved::asPreviewed).orElse(null),
        reportsAlreadyFiledForMonth,
        lumberLines(report, lumberResult),
        chipLines(report, derivedChipLines),
        totals(lumberResult, derivedChipLines),
        blockingErrors,
        findings.stream().filter(Predicate.not(MillReportFinding::isBlockingError)).toList());
  }

  /**
   * Nothing in the file can be accepted for a month staff have approved, or for one another
   * version of the mill number already reports; the header rules say so, and checking the lines
   * would only add noise.
   */
  private static boolean monthIsOpenForANewReport(Resolved mill) {
    return !mill.reportMonthApproved() && !mill.anotherVersionHasReportForMonth();
  }

  /**
   * Provisional, pending the business owner's decision on whether a mill that reports may have no
   * selling price zone. Lumber price ranges are set per zone, and the lumber rules refuse to skip
   * them, so lumber from a mill with no zone is a blocking error the ministry must resolve by
   * giving the mill a zone. Chips are still checked, because the chip rules accept a missing zone
   * by skipping only the price range. To let such mills report lumber, change only this method.
   */
  static Optional<MillReportFinding> lumberCannotBeCheckedWithoutZone(
      SubmittedMillReport report, String sellPriceZoneCode) {
    if (report.lumberLines().isEmpty()
        || (sellPriceZoneCode != null && !sellPriceZoneCode.isBlank())) {
      return Optional.empty();
    }
    return Optional.of(
        MillReportFinding.reportError(
            report.submitter().submitterXmlLineNumber(),
            MILL_SELL_PRICE_ZONE_MISSING,
            String.format(
                Locale.ROOT,
                "Mill number %d has no selling price zone recorded, so its lumber prices cannot be"
                    + " checked. Please contact the ministry to complete the mill record before"
                    + " you submit lumber.",
                report.submitter().millNumber())));
  }

  private static List<LumberLine> lumberLines(
      SubmittedMillReport report, LumberLineValidationResult lumberResult) {
    List<LumberLine> lumberLines = new ArrayList<>();
    for (int index = 0; index < report.lumberLines().size(); index++) {
      DerivedLumberValues derived = null;
      if (lumberResult != null) {
        DerivedLumberLine line = lumberResult.derivedLumberLines().get(index);
        derived =
            new DerivedLumberValues(
                line.lumberGroup(),
                line.lumberProductCode(),
                line.ispLumberVolConvFactorId(),
                line.thickness(),
                line.width(),
                line.convertedVolume(),
                line.averageUnitPrice());
      }
      lumberLines.add(new LumberLine(index + 1, report.lumberLines().get(index), derived));
    }
    return lumberLines;
  }

  private static List<ChipLine> chipLines(
      SubmittedMillReport report, List<DerivedChipLine> derivedChipLines) {
    List<ChipLine> chipLines = new ArrayList<>();
    for (int index = 0; index < report.chipLines().size(); index++) {
      DerivedChipValues derived = null;
      if (derivedChipLines != null) {
        DerivedChipLine line = derivedChipLines.get(index);
        derived =
            new DerivedChipValues(
                line.chipRollupCode(),
                line.chipVolumeConversionFactorId(),
                line.convertedVolume(),
                line.averageUnitPrice());
      }
      chipLines.add(new ChipLine(index + 1, report.chipLines().get(index), derived));
    }
    return chipLines;
  }

  private static Totals totals(
      LumberLineValidationResult lumberResult, List<DerivedChipLine> derivedChipLines) {
    if (lumberResult == null && derivedChipLines == null) {
      return null;
    }
    GroupTotals clsLumber = null;
    GroupTotals nonClsLumber = null;
    if (lumberResult != null) {
      clsLumber = lumberTotals(lumberResult.derivedLumberLines(), LumberGroup.CLS);
      nonClsLumber = lumberTotals(lumberResult.derivedLumberLines(), LumberGroup.NON_CLS);
    }
    GroupTotals chips =
        derivedChipLines == null
            ? null
            : new GroupTotals(
                derivedChipLines.size(),
                sum(derivedChipLines.stream().map(DerivedChipLine::totalSales).toList()),
                sum(derivedChipLines.stream().map(DerivedChipLine::convertedVolume).toList()));
    return new Totals(clsLumber, nonClsLumber, chips);
  }

  /** A line whose thickness and width unit is unknown belongs to neither group. */
  private static GroupTotals lumberTotals(
      List<DerivedLumberLine> derivedLumberLines, LumberGroup lumberGroup) {
    List<DerivedLumberLine> linesOfGroup =
        derivedLumberLines.stream().filter(line -> line.lumberGroup() == lumberGroup).toList();
    return new GroupTotals(
        linesOfGroup.size(),
        sum(linesOfGroup.stream().map(DerivedLumberLine::totalSales).toList()),
        sum(linesOfGroup.stream().map(DerivedLumberLine::convertedVolume).toList()));
  }

  /** Values that could not be derived are null and left out. */
  private static BigDecimal sum(List<BigDecimal> values) {
    return values.stream().filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
