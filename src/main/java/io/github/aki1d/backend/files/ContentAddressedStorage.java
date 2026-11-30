package io.github.aki1d.backend.files;

import io.github.aki1d.backend.shared.ApiException;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Stores file contents on the local file system under their SHA-256 hash.
 *
 * <ul>
 *   <li><b>No user input in paths:</b> the storage path is derived from the hash only, so names
 *       like {@code ../../etc/passwd} cannot escape the storage root.
 *   <li><b>Streaming:</b> the upload is copied in chunks while the hash and size are computed; it
 *       is never held in memory as a whole.
 *   <li><b>Atomic publish:</b> data is written to a temporary file and moved into place, so a crash
 *       mid-upload never leaves a truncated file under a valid hash.
 *   <li><b>Deduplication:</b> identical uploads share one blob.
 * </ul>
 *
 * <p>For several application instances, the same interface would be implemented on S3-compatible
 * object storage; local disk only works for a single instance or a shared volume.
 */
@Component
final class ContentAddressedStorage {

  private static final int BUFFER_SIZE = 8192;

  private final Path root;
  private final Path tmp;

  ContentAddressedStorage(@Value("${app.files.storage-root}") Path root) throws IOException {
    this.root = Files.createDirectories(root.toAbsolutePath().normalize());
    this.tmp = Files.createDirectories(this.root.resolve("tmp"));
  }

  record Stored(String sha256, long size, FileType type) {}

  /**
   * @throws ApiException 415 if the content is not an accepted type, 413 if it exceeds {@code
   *     maxBytes}
   */
  Stored store(InputStream input, long maxBytes) {
    try {
      Path tempFile = Files.createTempFile(tmp, "upload-", ".part");
      try {
        Stored stored = copyAndInspect(input, tempFile, maxBytes);
        publish(tempFile, pathFor(stored.sha256()));
        return stored;
      } finally {
        Files.deleteIfExists(tempFile);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not store upload", e);
    }
  }

  InputStream open(String sha256) throws IOException {
    return Files.newInputStream(pathFor(sha256));
  }

  private Stored copyAndInspect(InputStream input, Path target, long maxBytes) throws IOException {
    MessageDigest digest = sha256Digest();
    try (BufferedInputStream buffered = new BufferedInputStream(input);
        DigestInputStream hashing = new DigestInputStream(buffered, digest);
        OutputStream out = Files.newOutputStream(target)) {
      buffered.mark(FileType.MAX_SIGNATURE_LENGTH);
      byte[] header = new byte[FileType.MAX_SIGNATURE_LENGTH];
      int headerLength = buffered.readNBytes(header, 0, header.length);
      buffered.reset();
      FileType type =
          FileType.detect(header, headerLength)
              .orElseThrow(
                  () ->
                      new ApiException(
                          HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                          "unsupported-file-type",
                          "Only PNG, JPEG and PDF files are accepted."));

      byte[] buffer = new byte[BUFFER_SIZE];
      long total = 0;
      int read;
      while ((read = hashing.read(buffer)) != -1) {
        total += read;
        // Defence in depth: the multipart limit should already have stopped this.
        if (total > maxBytes) {
          throw new ApiException(
              HttpStatus.CONTENT_TOO_LARGE,
              "file-too-large",
              "File exceeds " + maxBytes + " bytes.");
        }
        out.write(buffer, 0, read);
      }
      return new Stored(HexFormat.of().formatHex(digest.digest()), total, type);
    }
  }

  private void publish(Path tempFile, Path target) throws IOException {
    Files.createDirectories(Objects.requireNonNull(target.getParent(), "blob path has a parent"));
    try {
      Files.move(tempFile, target, StandardCopyOption.ATOMIC_MOVE);
    } catch (FileAlreadyExistsException e) {
      // Same content was stored before; the existing blob is identical by definition.
    }
  }

  /** Two levels of fan-out ({@code ab/cd/abcd...}) keep directories small. */
  private Path pathFor(String sha256) {
    if (!sha256.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Not a SHA-256 hex digest");
    }
    return root.resolve(sha256.substring(0, 2)).resolve(sha256.substring(2, 4)).resolve(sha256);
  }

  private static MessageDigest sha256Digest() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required by every Java platform", e);
    }
  }
}
