package ca.bc.gov.nrs.isp.millreportvalidation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.DetailType;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.Kind;
import ca.bc.gov.nrs.isp.millreportvalidation.MillReportFinding.SubmittedDetail;
import org.junit.jupiter.api.Test;

class MillReportFindingTest {

  @Test
  void aReportErrorBlocksAndBelongsToNoDetail() {
    MillReportFinding finding =
        MillReportFinding.reportError(14, "REPORT_YEAR_OUT_OF_RANGE", "Report year 2010 ...");

    assertThat(finding.kind()).isEqualTo(Kind.BLOCKING_ERROR);
    assertThat(finding.isBlockingError()).isTrue();
    assertThat(finding.xmlLineNumber()).isEqualTo(14);
    assertThat(finding.submittedDetail()).isNull();
  }

  @Test
  void aDetailErrorBlocksAndNamesItsDetail() {
    SubmittedDetail secondLumberDetail = new SubmittedDetail(DetailType.LUMBER, 2);

    MillReportFinding finding =
        MillReportFinding.detailError(secondLumberDetail, 29, "SPECIES_INVALID", "Species ...");

    assertThat(finding.isBlockingError()).isTrue();
    assertThat(finding.submittedDetail()).isEqualTo(secondLumberDetail);
  }

  @Test
  void aDetailFlagDoesNotBlock() {
    SubmittedDetail firstChipDetail = new SubmittedDetail(DetailType.CHIP, 1);

    MillReportFinding finding =
        MillReportFinding.detailFlag(firstChipDetail, 44, "NEG_VOL", "Volume is negative.");

    assertThat(finding.kind()).isEqualTo(Kind.REVIEW_FLAG);
    assertThat(finding.isBlockingError()).isFalse();
    assertThat(finding.submittedDetail()).isEqualTo(firstChipDetail);
  }

  @Test
  void aReportEnteredWithoutAFileHasNoLineNumber() {
    assertThat(MillReportFinding.reportError(null, "NO_DETAIL_LINES", "...").xmlLineNumber())
        .isNull();
  }

  @Test
  void aDetailFindingNeedsItsDetail() {
    assertThatThrownBy(() -> MillReportFinding.detailFlag(null, 44, "NEG_VOL", "..."))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void refusesPositionsThatCannotExist() {
    assertThatThrownBy(() -> new SubmittedDetail(DetailType.LUMBER, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> MillReportFinding.reportError(0, "CODE", "..."))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
