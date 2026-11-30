package io.github.aki1d.backend.files;

import java.util.Arrays;
import java.util.Optional;

/**
 * Accepted upload types, recognised by their magic bytes.
 *
 * <p>The client-supplied {@code Content-Type} and file extension are not trusted: both are chosen
 * by the uploader. An HTML file renamed to {@code photo.png} must not be stored and later served as
 * something a browser might render.
 */
enum FileType {
  PNG("image/png", ".png", new int[] {0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}),
  JPEG("image/jpeg", ".jpg", new int[] {0xFF, 0xD8, 0xFF}),
  PDF("application/pdf", ".pdf", new int[] {0x25, 0x50, 0x44, 0x46, 0x2D}); // "%PDF-"

  static final int MAX_SIGNATURE_LENGTH = 8;

  private final String mediaType;
  private final String extension;
  private final int[] signature;

  FileType(String mediaType, String extension, int[] signature) {
    this.mediaType = mediaType;
    this.extension = extension;
    this.signature = signature;
  }

  String mediaType() {
    return mediaType;
  }

  String extension() {
    return extension;
  }

  static Optional<FileType> detect(byte[] header, int length) {
    return Arrays.stream(values()).filter(type -> type.matches(header, length)).findFirst();
  }

  private boolean matches(byte[] header, int length) {
    if (length < signature.length) {
      return false;
    }
    for (int i = 0; i < signature.length; i++) {
      if ((header[i] & 0xFF) != signature[i]) {
        return false;
      }
    }
    return true;
  }
}
