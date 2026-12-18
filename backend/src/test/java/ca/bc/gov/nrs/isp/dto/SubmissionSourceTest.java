package ca.bc.gov.nrs.isp.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SubmissionSourceTest {

  @Test
  void theTrackingNumberRangeTellsTheSourceApart() {
    assertThat(SubmissionSource.fromSubmissionId(null)).isEqualTo(SubmissionSource.STAFF_ENTRY);
    assertThat(SubmissionSource.fromSubmissionId(1L)).isEqualTo(SubmissionSource.ESF);
    assertThat(SubmissionSource.fromSubmissionId(4_999_999L)).isEqualTo(SubmissionSource.ESF);
    assertThat(SubmissionSource.fromSubmissionId(5_000_000L))
        .isEqualTo(SubmissionSource.DIRECT_UPLOAD);
    assertThat(SubmissionSource.fromSubmissionId(9_999_999_999L))
        .isEqualTo(SubmissionSource.DIRECT_UPLOAD);
  }
}
