package ca.bc.gov.nrs.isp.reporting;

import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import com.lowagie.text.pdf.BaseFont;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * OpenPDF's bundled Unicode font, Liberation Sans, which every PDF embeds so mill and contact names
 * keep their letters. {@code report-fonts.xml} names the same file for reports.
 */
public final class PdfFont {

  private PdfFont() {}

  public static BaseFont load() {
    try {
      return BaseFont.createFont(
          "font-fallback/LiberationSans-Regular.ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot load the PDF font", e);
    }
  }

  /** Refuses text with a letter the font does not have, which the PDF would leave out. */
  public static void requirePrintable(BaseFont font, String text) {
    if (text.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !font.charExists(c))) {
      throw new ValidationConstraintViolationException(
          "The PDF font cannot display all characters in these results. Export as CSV instead.");
    }
  }
}
