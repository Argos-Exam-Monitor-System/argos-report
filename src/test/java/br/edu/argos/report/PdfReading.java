package br.edu.argos.report;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.text.PDFTextStripper;

/** Leitura dos PDFs gerados nos testes: corpo, apêndice e marcadores. */
final class PdfReading {
  static final String APPENDIX = "Referências técnicas";
  static final Pattern UUID =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final Pattern REFERENCE_ROW = Pattern.compile("^(#\\d+)\\s.*");

  private PdfReading() {}

  static String normalized(String text) {
    return text.replaceAll("\\s+", " ");
  }

  static String pages(PDDocument document, int first, int last) throws IOException {
    var stripper = new PDFTextStripper();
    stripper.setStartPage(first);
    stripper.setEndPage(last);
    return stripper.getText(document);
  }

  /** Primeira página do apêndice de referências técnicas. */
  static int appendixPage(PDDocument document) throws IOException {
    for (int page = 1; page <= document.getNumberOfPages(); page++) {
      if (pages(document, page, page).contains(APPENDIX)) {
        return page;
      }
    }
    throw new AssertionError("PDF sem apêndice de referências técnicas");
  }

  static String body(PDDocument document) throws IOException {
    return pages(document, 1, appendixPage(document) - 1);
  }

  static String appendix(PDDocument document) throws IOException {
    return pages(document, appendixPage(document), document.getNumberOfPages());
  }

  /** Linhas do apêndice por número de referência, com as linhas seguintes da mesma linha. */
  static Map<String, String> references(PDDocument document) throws IOException {
    var rows = new LinkedHashMap<String, String>();
    String current = null;
    for (var line : appendix(document).lines().map(String::strip).toList()) {
      var row = REFERENCE_ROW.matcher(line);
      if (row.matches()) {
        current = row.group(1);
        rows.put(current, line);
      } else if (current != null && line.startsWith("Captura")) {
        rows.put(current, rows.get(current) + "\n" + line);
      }
    }
    return rows;
  }

  static List<String> outline(PDDocument document) {
    var titles = new ArrayList<String>();
    var outline = document.getDocumentCatalog().getDocumentOutline();
    if (outline != null) {
      for (PDOutlineItem item : outline.children()) {
        titles.add(item.getTitle());
        for (PDOutlineItem child : item.children()) {
          titles.add("  " + child.getTitle());
        }
      }
    }
    return titles;
  }
}
