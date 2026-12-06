package br.edu.argos.report;

import br.edu.argos.report.model.SessionReportData.ReportSession;
import java.awt.Dimension;
import java.awt.geom.Dimension2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.sf.jasperreports.engine.DefaultJasperReportsContext;
import net.sf.jasperreports.engine.JRException;
import net.sf.jasperreports.engine.JasperExportManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperReport;
import net.sf.jasperreports.engine.JasperReportsContext;
import net.sf.jasperreports.engine.data.JRMapCollectionDataSource;
import net.sf.jasperreports.engine.type.ImageTypeEnum;
import net.sf.jasperreports.engine.util.JRImageLoader;
import net.sf.jasperreports.engine.util.JRLoader;
import net.sf.jasperreports.engine.xml.JRXmlTemplateLoader;
import net.sf.jasperreports.renderers.DimensionRenderable;
import net.sf.jasperreports.renderers.SimpleDataRenderer;

/** Apresentação compartilhada pelos relatórios geral e individual. */
final class ReportFormatting {
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneOffset.UTC);

  private ReportFormatting() {}

  static String time(Instant value) {
    return value == null ? "Não informado" : TIME.format(value);
  }

  static String optional(String value) {
    return value == null || value.isBlank() ? "Não informado" : value;
  }

  static String quantity(long count, String singular, String plural) {
    return count + " " + (count == 1 ? singular : plural);
  }

  static String eventLabel(String type) {
    return switch (type) {
      case "monitoring_started" -> "Monitoramento iniciado";
      case "monitoring_stopped" -> "Monitoramento encerrado";
      case "process_started" -> "Programa aberto";
      case "process_ended" -> "Programa fechado";
      case "window_focus_changed" -> "Troca de janela em foco";
      case "window_hidden_from_capture" -> "Janela oculta da captura";
      case "browser_url_changed" -> "Endereço do navegador alterado";
      case "browser_ai_sidebar_opened" -> "Painel de IA aberto no navegador";
      case "browser_extension_detected" -> "Extensão do navegador detectada";
      case "vscode_extension_detected" -> "Extensão do VS Code detectada";
      case "monitor_connected" -> "Monitor adicional conectado";
      case "removable_storage_connected" -> "Dispositivo de armazenamento conectado";
      case "network_changed" -> "Rede alterada";
      case "proxy_changed" -> "Proxy alterado";
      case "virtual_machine_detected" -> "Máquina virtual detectada";
      case "debugger_attached" -> "Depurador detectado";
      case "clock_changed" -> "Relógio do sistema alterado";
      case "windows_session_locked" -> "Sessão do Windows bloqueada";
      case "windows_session_switched" -> "Troca de sessão do Windows";
      case "windows_user_mismatch" -> "Conta do Windows divergente";
      case "client_tampering_detected" -> "Alteração do cliente detectada";
      default -> "Evento de monitoramento";
    };
  }

  static String participationLabel(String status) {
    return switch (status) {
      case "pending" -> "Pendente";
      case "approved" -> "Aprovada";
      case "rejected" -> "Rejeitada";
      case "ended" -> "Encerrada";
      default -> "Estado não informado";
    };
  }

  static String captureLabel(br.edu.argos.report.model.SessionReportData.ReportEvidence evidence) {
    if (evidence == null) {
      return "Captura indisponível";
    }
    return switch (evidence.status()) {
      case "received" -> "Captura do alerta";
      case "received_late" -> "Captura do alerta · recebida com atraso";
      case "pending" -> "Captura indisponível · recebimento pendente";
      case "inconsistent" -> "Captura indisponível · arquivo inconsistente";
      case "not_received" -> "Captura indisponível · não recebida";
      default -> "Captura indisponível";
    };
  }

  static String alertDetails(String item, Instant reviewedAt) {
    var details = new java.util.ArrayList<String>();
    if (item != null && !item.isBlank()) {
      details.add("Item associado: " + item);
    }
    if (reviewedAt != null) {
      details.add("Analisado em " + time(reviewedAt) + " UTC");
    }
    return String.join("\n", details);
  }

  static byte[] pdf(
      String model,
      ReportSession session,
      String summary,
      UUID participation,
      List<Map<String, ?>> rows)
      throws IOException, JRException {
    var parameters = new HashMap<String, Object>();
    parameters.put("SESSION_TITLE", session.title());
    var closure =
        switch (session.closureType() == null ? "" : session.closureType()) {
          case "teacher" -> "Pelo professor";
          case "deadline" -> "Automático, no horário limite";
          default -> session.endedAt() == null ? "Sessão em andamento" : "Não informado";
        };
    parameters.put(
        "SESSION_DETAILS",
        "Turma: "
            + session.classGroup()
            + "   ·   Professor: "
            + session.teacher().name()
            + "\nInício: "
            + time(session.startedAt())
            + "   ·   Fim: "
            + time(session.endedAt())
            + "\nEncerramento: "
            + closure
            + "   ·   Horários em UTC");
    parameters.put("SUMMARY", summary);
    parameters.put(
        "AUDIT_REF",
        "Sessão: "
            + session.id()
            + (participation == null ? "" : " · Participação: " + participation));
    try (var template = resource(model + ".jasper");
        var styles = resource("report-styles.jrtx");
        var logo = resource("argos-horizontal-light.jpg")) {
      parameters.put("STYLES", JRXmlTemplateLoader.load(styles));
      // Seleciona a faixa útil do arquivo oficial de 1024 × 1024.
      parameters.put("LOGO", ImageIO.read(logo).getSubimage(104, 414, 816, 196));
      var report = (JasperReport) JRLoader.loadObject(template);
      return JasperExportManager.exportReportToPdf(
          JasperFillManager.fillReport(report, parameters, new JRMapCollectionDataSource(rows)));
    }
  }

  private static InputStream resource(String name) throws IOException {
    var stream = ReportFormatting.class.getResourceAsStream("/reports/" + name);
    if (stream == null) {
      throw new IOException("Recurso do relatório ausente: " + name);
    }
    return stream;
  }

  static SimpleDataRenderer capture(BufferedImage original) throws JRException {
    if (original == null) {
      return null;
    }
    var image = EvidenceImages.fit(original);
    // Dimensões de impressão independentes dos pixels incorporados pela R4.
    double scale = Math.min(1, Math.min(448.0 / image.getWidth(), 192.0 / image.getHeight()));
    var bytes =
        JRImageLoader.getInstance(DefaultJasperReportsContext.getInstance())
            .loadBytesFromAwtImage(image, ImageTypeEnum.JPEG);
    return new Capture(
        bytes,
        new Dimension(
            Math.max(1, (int) Math.round(image.getWidth() * scale)),
            Math.max(1, (int) Math.round(image.getHeight() * scale))));
  }

  private static final class Capture extends SimpleDataRenderer implements DimensionRenderable {
    private final Dimension size;

    Capture(byte[] data, Dimension size) {
      super(data);
      this.size = size;
    }

    @Override
    public Dimension2D getDimension(JasperReportsContext context) {
      return new Dimension(size);
    }
  }
}
