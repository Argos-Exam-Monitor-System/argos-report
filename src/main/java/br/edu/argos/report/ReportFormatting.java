package br.edu.argos.report;

import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.model.SessionReportData.ReportSession;
import java.awt.Dimension;
import java.awt.geom.Dimension2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
  static final String NOT_INFORMED = "Não informado";
  private static final DateTimeFormatter FULL =
      DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneOffset.UTC);
  private static final DateTimeFormatter CLOCK =
      DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneOffset.UTC);
  private static final DateTimeFormatter DAY =
      DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneOffset.UTC);

  private ReportFormatting() {}

  /** Data UTC de referência: a do início da sessão, ou a da criação se ela não começou. */
  static LocalDate sessionDay(ReportSession session) {
    Instant reference = session.startedAt() != null ? session.startedAt() : session.createdAt();
    return reference == null ? null : LocalDate.ofInstant(reference, ZoneOffset.UTC);
  }

  static String day(LocalDate value) {
    return value == null ? NOT_INFORMED : DAY.format(value);
  }

  /** Só a hora quando cai na data de referência; a data completa nos demais casos. */
  static String time(Instant value, LocalDate day) {
    if (value == null) {
      return NOT_INFORMED;
    }
    return sameDay(value, day) ? CLOCK.format(value) : FULL.format(value);
  }

  static String range(Instant start, Instant end, LocalDate day) {
    return time(start, day) + " – " + time(end, day);
  }

  static String reviewed(Instant reviewedAt, LocalDate day) {
    if (reviewedAt == null) {
      return null;
    }
    return (sameDay(reviewedAt, day) ? "Analisado às " : "Analisado em ") + time(reviewedAt, day);
  }

  private static boolean sameDay(Instant value, LocalDate day) {
    return day != null && day.equals(LocalDate.ofInstant(value, ZoneOffset.UTC));
  }

  static String optional(String value) {
    return value == null || value.isBlank() ? NOT_INFORMED : value;
  }

  static String plural(long count, String singular, String plural) {
    return count == 1 ? singular : plural;
  }

  static String lines(String... values) {
    var present = new ArrayList<String>();
    for (var value : values) {
      if (value != null && !value.isBlank()) {
        present.add(value);
      }
    }
    return present.isEmpty() ? null : String.join("\n", present);
  }

  static String item(String blacklistItem) {
    return blacklistItem == null || blacklistItem.isBlank()
        ? null
        : "Item associado: " + blacklistItem;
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
      case "participant_disconnected" -> "Participante sem sinal";
      case "participant_reconnected" -> "Participante voltou a dar sinal";
      case "participant_left" -> "Saída voluntária confirmada";
      case "simultaneous_connection" -> "Conexão simultânea em dois computadores";
      case "computer_switch_authorized" -> "Troca de computador aprovada";
      case "hmac_key_reissued" -> "Chave de integridade entregue";
      case "client_restarted_offline" -> "Cliente reiniciado sem rede";
      case "event_chain_broken" -> "Falha na sequência de eventos";
      case "evidence_inconsistent" -> "Captura diferente da declarada";
      case "evidence_event_missing" -> "Captura sem evento correspondente";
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

  static String closureLabel(ReportSession session) {
    return switch (session.closureType() == null ? "" : session.closureType()) {
      case "teacher" -> "Pelo professor";
      case "deadline" -> "No horário-limite";
      default -> session.endedAt() == null ? "Em andamento" : NOT_INFORMED;
    };
  }

  /** Observação sobre a captura; nula quando a imagem está no PDF sem ressalvas. */
  static String captureNote(ReportEvidence evidence, String origin) {
    if (evidence == null) {
      // Eventos gerados pela API não têm print: quem captura a tela é o cliente.
      return "server".equals(origin)
          ? "Detectado pelo servidor, sem captura"
          : "Captura indisponível";
    }
    return switch (evidence.status()) {
      case "received" -> null;
      case "received_late" -> "Captura recebida com atraso";
      case "pending" -> "Captura indisponível · recebimento pendente";
      case "inconsistent" -> "Captura indisponível · arquivo inconsistente";
      case "not_received" -> "Captura indisponível · não recebida";
      default -> "Captura indisponível";
    };
  }

  /** Identificadores do apêndice, um por linha; omite a captura quando não há evidência. */
  static String ids(String firstLabel, Object first, String secondLabel, Object second) {
    return firstLabel + "  " + first + (second == null ? "" : "\n" + secondLabel + "  " + second);
  }

  static Map<String, Object> row(String section, String kind) {
    var row = new HashMap<String, Object>();
    row.put("section", section);
    row.put("kind", kind);
    return row;
  }

  /** Abertura comum: tipo, título, grade de contexto com cinco itens e quatro indicadores. */
  record Header(
      String kind,
      String title,
      String subtitle,
      String pageTitle,
      List<String> metaLabels,
      List<String> metaValues,
      List<String> kpiValues,
      List<String> kpiLabels) {
    Header {
      Objects.requireNonNull(title);
      if (metaLabels.size() != 5 || metaValues.size() != 5) {
        throw new IllegalArgumentException("A abertura tem cinco itens de contexto");
      }
      if (kpiValues.size() != 4 || kpiLabels.size() != 4) {
        throw new IllegalArgumentException("A abertura tem quatro indicadores");
      }
    }
  }

  static byte[] pdf(String model, Header header, List<Map<String, ?>> rows)
      throws IOException, JRException {
    var parameters = new HashMap<String, Object>();
    parameters.put("REPORT_KIND", header.kind());
    parameters.put("TITLE", header.title());
    parameters.put("SUBTITLE", header.subtitle());
    parameters.put("PAGE_TITLE", header.pageTitle());
    parameters.put("META_LABELS", header.metaLabels());
    parameters.put("META_VALUES", header.metaValues());
    parameters.put("KPI_VALUES", header.kpiValues());
    parameters.put("KPI_LABELS", header.kpiLabels());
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
