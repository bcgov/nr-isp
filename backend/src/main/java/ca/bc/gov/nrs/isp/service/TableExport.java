package ca.bc.gov.nrs.isp.service;

import ca.bc.gov.nrs.isp.reporting.PdfFont;
import ca.bc.gov.nrs.isp.reporting.SpreadsheetFormulas;
import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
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
    BaseFont baseFont = PdfFont.load();
    Font font = new Font(baseFont, 8);
    PdfPTable table = new PdfPTable(headers.size());
    table.setWidthPercentage(100);
    table.setSpacingBefore(10);
    table.setHeaderRows(1);
    headers.forEach(header -> table.addCell(new Phrase(header, font)));
    for (List<String> row : rows) {
      for (String cell : row) {
        String text = Objects.toString(cell, "");
        PdfFont.requirePrintable(baseFont, text);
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

  private static String csvLine(List<String> cells) {
    return cells.stream().map(TableExport::csvField).collect(Collectors.joining(",")) + "\n";
  }

  /**
   * An RFC 4180 field: quoted, with quotes doubled, so commas and quotes stay in their column.
   * Contact names come from mills' own submissions, so none may run as a formula.
   */
  private static String csvField(String value) {
    if (value == null) {
      return "\"\"";
    }
    return "\"" + SpreadsheetFormulas.asText(value).replace("\"", "\"\"") + "\"";
  }
}
