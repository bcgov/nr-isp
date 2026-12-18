package ca.bc.gov.nrs.isp.service;

import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** Writes a table of text cells as CSV or as a landscape PDF. A null cell is written empty. */
final class TableExport {

  private static final Font PDF_FONT = FontFactory.getFont(FontFactory.HELVETICA, 8);

  private TableExport() {}

  static byte[] csv(List<String> headers, List<List<String>> rows) {
    StringBuilder csv = new StringBuilder(csvLine(headers));
    rows.forEach(row -> csv.append(csvLine(row)));
    return csv.toString().getBytes(StandardCharsets.UTF_8);
  }

  static byte[] pdf(String title, List<String> headers, List<List<String>> rows) {
    ByteArrayOutputStream pdf = new ByteArrayOutputStream();
    Document document = new Document(PageSize.A4.rotate());
    PdfWriter.getInstance(document, pdf);
    document.open();
    document.add(new Paragraph(title));
    PdfPTable table = new PdfPTable(headers.size());
    table.setWidthPercentage(100);
    table.setSpacingBefore(10);
    table.setHeaderRows(1);
    headers.forEach(header -> table.addCell(new Phrase(header, PDF_FONT)));
    rows.forEach(
        row ->
            row.forEach(cell -> table.addCell(new Phrase(Objects.toString(cell, ""), PDF_FONT))));
    document.add(table);
    document.close();
    return pdf.toByteArray();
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
