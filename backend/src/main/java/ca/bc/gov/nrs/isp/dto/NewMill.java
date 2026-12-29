package ca.bc.gov.nrs.isp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Body of {@code POST /mills}, which adds a new mill number, and of {@code POST
 * /mills/{millNumber}/versions}, which adds a version of an existing one. A missing expiry date
 * leaves the version open-ended. Limits match the {@code MILL} columns. A selling price zone and
 * comments are required, as in the original ISP, although their columns allow none.
 */
public record NewMill(
    @NotNull Long millNumber,
    @NotBlank @Size(max = 100) String millName,
    @NotBlank @Size(max = 2) String ispSellPriceZoneCode,
    @NotBlank @Size(max = 8) String clientNumber,
    @NotBlank @Size(max = 2) String clientLocnCode,
    @NotNull LocalDate effectiveDate,
    LocalDate expiryDate,
    @NotBlank @Size(max = 4000) String comments) {

  public NewMill {
    // Whitespace around a name would let two mills have the same one.
    millName = millName == null ? null : millName.strip();
  }
}
