package br.edu.argos.report;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** Redução em memória após a validação do JPEG original pelo carregador. */
final class EvidenceImages {
  // Ambos os JRXML reservam 515 pontos de largura. 150 dpi preservam detalhes do print.
  private static final int MAX_WIDTH = (int) Math.ceil(515 * 150.0 / 72);

  private EvidenceImages() {}

  static BufferedImage fit(BufferedImage source) {
    if (source == null || source.getWidth() <= MAX_WIDTH) {
      return source;
    }
    int height =
        Math.max(1, (int) Math.round(source.getHeight() * (double) MAX_WIDTH / source.getWidth()));
    var resized = new BufferedImage(MAX_WIDTH, height, BufferedImage.TYPE_INT_RGB);
    var graphics = resized.createGraphics();
    try {
      graphics.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      graphics.drawImage(source, 0, 0, MAX_WIDTH, height, null);
    } finally {
      graphics.dispose();
    }
    return resized;
  }
}
