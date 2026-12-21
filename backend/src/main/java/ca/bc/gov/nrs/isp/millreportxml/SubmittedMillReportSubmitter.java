package ca.bc.gov.nrs.isp.millreportxml;

/**
 * The mill and contact named in {@code isp:ISPSubmitter}, as submitted. See {@link
 * SubmittedMillReport} for how absent and empty values appear.
 *
 * @param submitterXmlLineNumber line of the {@code isp:ISPSubmitter} start tag
 * @param millNumber {@code isp:millNumber}, 0 to 9999 by the schema
 * @param contactName {@code isp:contactName}
 * @param contactEmail {@code isp:contactEmail}
 * @param contactPhone {@code isp:contactPhone}; the schema sets no pattern
 * @param contactPhoneExtension digits of {@code isp:contactPhoneExtension}, including leading
 *     zeros, or null when absent
 */
public record SubmittedMillReportSubmitter(
    int submitterXmlLineNumber,
    int millNumber,
    String contactName,
    String contactEmail,
    String contactPhone,
    String contactPhoneExtension) {}
