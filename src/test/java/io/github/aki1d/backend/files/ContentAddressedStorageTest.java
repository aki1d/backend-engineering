package io.github.aki1d.backend.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.aki1d.backend.shared.ApiException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ContentAddressedStorageTest {

  private static final byte[] PDF = "%PDF-1.7\nhello".getBytes(StandardCharsets.US_ASCII);

  @TempDir Path root;

  @Test
  void storesUnderTheContentHashAndCanReadItBack() throws Exception {
    ContentAddressedStorage storage = new ContentAddressedStorage(root);

    var stored = storage.store(new ByteArrayInputStream(PDF), 1_000);

    assertThat(stored.type()).isEqualTo(FileType.PDF);
    assertThat(stored.size()).isEqualTo(PDF.length);
    try (InputStream in = storage.open(stored.sha256())) {
      assertThat(in.readAllBytes()).isEqualTo(PDF);
    }
  }

  @Test
  void identicalUploadsAreStoredOnce() throws Exception {
    ContentAddressedStorage storage = new ContentAddressedStorage(root);

    var first = storage.store(new ByteArrayInputStream(PDF), 1_000);
    var second = storage.store(new ByteArrayInputStream(PDF), 1_000);

    assertThat(second.sha256()).isEqualTo(first.sha256());
    assertThat(blobCount()).isEqualTo(1);
  }

  @Test
  void rejectsUnknownContentAndLeavesNoTemporaryFiles() throws Exception {
    ContentAddressedStorage storage = new ContentAddressedStorage(root);
    byte[] html = "<html>".getBytes(StandardCharsets.US_ASCII);

    assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(html), 1_000))
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).code())
        .isEqualTo("unsupported-file-type");
    assertThat(blobCount()).isZero();
    try (Stream<Path> tmp = Files.list(root.resolve("tmp"))) {
      assertThat(tmp).isEmpty();
    }
  }

  @Test
  void enforcesTheSizeLimitWhileStreaming() throws Exception {
    ContentAddressedStorage storage = new ContentAddressedStorage(root);

    assertThatThrownBy(() -> storage.store(new ByteArrayInputStream(PDF), PDF.length - 1))
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).code())
        .isEqualTo("file-too-large");
    assertThat(blobCount()).isZero();
  }

  @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
  @CsvSource({
    "report.pdf, report.pdf",
    "../../etc/passwd, passwd.pdf",
    "C:\\Users\\me\\scan.PDF, scan.pdf",
    "invoice.exe, invoice.pdf",
    "'', file.pdf",
    ".hidden, .hidden.pdf"
  })
  void displayNameDropsPathsAndUsesTheDetectedExtension(String original, String expected) {
    assertThat(FileController.displayName(original, FileType.PDF)).isEqualTo(expected);
  }

  private long blobCount() throws Exception {
    try (Stream<Path> files = Files.walk(root)) {
      return files
          .filter(Files::isRegularFile)
          .filter(path -> !path.getParent().getFileName().toString().equals("tmp"))
          .count();
    }
  }
}
