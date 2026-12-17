package ca.bc.gov.nrs.isp.millreportxml;

import java.math.BigDecimal;

/**
 * One {@code isp:ISPChipDetail} as submitted. Rollup species and conversion are derived later from
 * these values. See {@link SubmittedMillReport} for how absent and empty values appear.
 *
 * @param xmlLineNumber line of the {@code isp:ISPChipDetail} start tag
 * @param species {@code isp:species}
 * @param rollupSpecies {@code isp:rollupSpecies}
 * @param unitOfMeasure {@code isp:unitOfMeasure}
 * @param wholeLogIndicator {@code isp:wholeLogInd}, {@code Y} or {@code N} by the schema
 * @param destinationCode {@code isp:destinationCode}
 * @param destinationDescription {@code isp:destinationDescription}
 * @param volume {@code isp:volume}; negative for a credit
 * @param amount {@code isp:amount}; negative for a credit
 * @param invoiceNumber {@code isp:invoiceNumber}
 */
public record SubmittedChipLine(
    int xmlLineNumber,
    String species,
    String rollupSpecies,
    String unitOfMeasure,
    String wholeLogIndicator,
    String destinationCode,
    String destinationDescription,
    BigDecimal volume,
    BigDecimal amount,
    String invoiceNumber) {}
