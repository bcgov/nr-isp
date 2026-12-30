package ca.bc.gov.nrs.isp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Body of {@code PUT /mills/{millId}}: the new values of one mill version, and the revision count
 * the user read before editing it. The mill number is not part of an edit: it is what makes the
 * versions one mill. Limits match the {@code MILL} columns. A selling price zone and comments
 * are required, as in the original ISP, although their columns allow none: a mill recorded without
 * either is given it when it is next edited.
 */
public record MillUpdate(
    @NotBlank @Size(max = 100) String millName,
    @NotBlank @Size(max = 2) String ispSellPriceZoneCode,
    @NotBlank @Size(max = 8) String clientNumber,
    @NotBlank @Size(max = 2) String clientLocnCode,
    @NotNull LocalDate effectiveDate,
    @NotNull LocalDate expiryDate,
    @NotBlank @Size(max = 4000) String comments,
    @NotNull Integer revisionCount) {

  public MillUpdate {
    // Whitespace around a name would let two mills have the same one.
    millName = millName == null ? null : millName.strip();
  }
}
