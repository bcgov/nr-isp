package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.exception.ValidationConstraintViolationException;
import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** Writes a table of text cells as CSV or as a landscape PDF. A null cell is written empty. */
final class TableExport {

  private TableExport() {}

  static byte[] csv(List<String> headers, List<List<String>> rows) {
    StringBuilder csv = new StringBuilder(csvLine(headers));
    rows.forEach(row -> csv.append(csvLine(row)));
    return csv.toString().getBytes(StandardCharsets.UTF_8);
  }

  static byte[] pdf(String title, List<String> headers, List<List<String>> rows) {
    Font font = tableFont();
    PdfPTable table = new PdfPTable(headers.size());
    table.setWidthPercentage(100);
    table.setSpacingBefore(10);
    table.setHeaderRows(1);
    headers.forEach(header -> table.addCell(new Phrase(header, font)));
    for (List<String> row : rows) {
      for (String cell : row) {
        String text = Objects.toString(cell, "");
        if (text.codePoints()
            .anyMatch(c -> !Character.isWhitespace(c) && !font.getBaseFont().charExists(c))) {
          throw new ValidationConstraintViolationException(
              "The PDF font cannot display all characters in these results. Export as CSV instead.");
        }
        table.addCell(new Phrase(text, font));
      }
    }
    ByteArrayOutputStream pdf = new ByteArrayOutputStream();
    try (Document document = new Document(PageSize.A4.rotate())) {
      PdfWriter.getInstance(document, pdf);
      document.open();
      document.add(new Paragraph(title));
      document.add(table);
    }
    return pdf.toByteArray();
  }

  /** Embed OpenPDF's bundled Unicode font so mill and contact names survive the export. */
  private static Font tableFont() {
    try {
      return new Font(
          BaseFont.createFont(
              "font-fallback/LiberationSans-Regular.ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED),
          8);
    } catch (IOException e) {
      throw new UncheckedIOException("Cannot load the PDF font", e);
    }
  }

  private static String csvLine(List<String> cells) {
    return cells.stream().map(TableExport::csvField).collect(Collectors.joining(",")) + "\n";
  }

  /**
   * An RFC 4180 field: quoted, with quotes doubled, so commas and quotes stay in their column.
   * Contact names come from mills' own submissions, so a value a spreadsheet would run as a
   * formula gets a leading apostrophe and opens as text.
   */
  private static String csvField(String value) {
    if (value == null) {
      return "\"\"";
    }
    boolean startsLikeAFormula = !value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0;
    String text = startsLikeAFormula ? "'" + value : value;
    return "\"" + text.replace("\"", "\"\"") + "\"";
  }
}
