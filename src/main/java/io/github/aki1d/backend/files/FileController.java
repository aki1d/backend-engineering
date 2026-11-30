package io.github.aki1d.backend.files;

import io.github.aki1d.backend.security.CurrentUser;
import io.github.aki1d.backend.shared.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/files")
class FileController {

  private static final int MAX_NAME_LENGTH = 255;

  private final ContentAddressedStorage storage;
  private final StoredFileRepository files;
  private final Clock clock;
  private final long maxBytes;

  FileController(
      ContentAddressedStorage storage,
      StoredFileRepository files,
      Clock clock,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxFileSize) {
    this.storage = storage;
    this.files = files;
    this.clock = clock;
    this.maxBytes = maxFileSize.toBytes();
  }

  record FileResponse(UUID id, String name, String contentType, long size, String sha256) {

    static FileResponse from(StoredFile file) {
      return new FileResponse(
          file.getId(), file.originalName(), file.contentType(), file.sizeBytes(), file.sha256());
    }
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  ResponseEntity<FileResponse> upload(
      @AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile upload)
      throws IOException {
    if (upload.isEmpty()) {
      throw ApiException.badRequest("empty-file", "The uploaded file is empty.");
    }
    ContentAddressedStorage.Stored stored;
    try (InputStream input = upload.getInputStream()) {
      stored = storage.store(input, maxBytes);
    }
    StoredFile file =
        files.save(
            new StoredFile(
                CurrentUser.id(jwt),
                displayName(upload.getOriginalFilename(), stored.type()),
                stored.type().mediaType(),
                stored.size(),
                stored.sha256(),
                clock.instant()));
    return ResponseEntity.created(URI.create("/api/v1/files/" + file.getId()))
        .body(FileResponse.from(file));
  }

  @GetMapping("/{fileId}")
  ResponseEntity<InputStreamResource> download(
      @AuthenticationPrincipal Jwt jwt, @PathVariable UUID fileId) throws IOException {
    StoredFile file =
        files
            .findById(fileId)
            .filter(f -> f.ownerId().equals(CurrentUser.id(jwt)) || CurrentUser.isAdmin(jwt))
            .orElseThrow(() -> ApiException.notFound("File", fileId));
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(file.contentType()))
        .contentLength(file.sizeBytes())
        // "attachment" plus nosniff: the browser downloads the file instead of rendering it.
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(file.originalName(), StandardCharsets.UTF_8)
                .build()
                .toString())
        .header("X-Content-Type-Options", "nosniff")
        .body(new InputStreamResource(storage.open(file.sha256())));
  }

  /**
   * The original name is kept for display only. Path separators and control characters are removed,
   * and the extension is set from the detected type, never taken from the client.
   */
  static String displayName(String original, FileType type) {
    String base = original == null ? "" : original;
    base = base.replaceAll(".*[/\\\\]", "").replaceAll("[\\p{Cntrl}\"]", "");
    int dot = base.lastIndexOf('.');
    if (dot > 0) {
      base = base.substring(0, dot);
    }
    if (base.isBlank()) {
      base = "file";
    }
    int maxBase = MAX_NAME_LENGTH - type.extension().length();
    return (base.length() > maxBase ? base.substring(0, maxBase) : base) + type.extension();
  }
}
