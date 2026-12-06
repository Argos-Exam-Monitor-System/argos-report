package br.edu.argos.report;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Prepara as imagens T08 pelo CLI; Testcontainers administra seu ciclo de vida. */
final class MinioTestImages {
  private MinioTestImages() {}

  static String build(String target, String serverRelease, String clientRelease) {
    String image = "argos-report-test-minio-" + target + ":t08";
    Path log = Path.of("target/minio/build-" + target + ".log").toAbsolutePath();
    try {
      Files.createDirectories(log.getParent());
      var command =
          new ProcessBuilder(
              "docker",
              "build",
              "--target",
              target,
              "--build-arg",
              "MINIO_VERSION=" + serverRelease,
              "--build-arg",
              "MC_VERSION=" + clientRelease,
              "--tag",
              image,
              "src/test/resources/minio");
      command.environment().put("DOCKER_BUILDKIT", "1");
      var process = command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
      try {
        if (!process.waitFor(15, TimeUnit.MINUTES)) {
          process.destroyForcibly();
          throw new IllegalStateException("Timeout no build MinIO; consulte " + log);
        }
      } catch (InterruptedException interrupted) {
        process.destroyForcibly();
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Build MinIO interrompido", interrupted);
      }
      if (process.exitValue() != 0) {
        throw new IllegalStateException("Falha no build MinIO; consulte " + log);
      }
      return image;
    } catch (IOException failure) {
      throw new IllegalStateException(
          "Docker CLI necessário para construir as imagens T08", failure);
    }
  }
}
