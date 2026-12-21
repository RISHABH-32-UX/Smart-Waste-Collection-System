package com.capstone.smartwaste.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/uploads")
public class MediaController {
  private final JdbcTemplate jdbc;
  private final Path uploadDirectory;
  public MediaController(JdbcTemplate jdbc, @Value("${app.storage.local-directory}") String directory) {
    this.jdbc = jdbc; this.uploadDirectory = Path.of(directory).toAbsolutePath().normalize();
  }

  @PostMapping(consumes = "multipart/form-data") @ResponseStatus(HttpStatus.CREATED)
  public UploadResponse upload(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file) throws IOException {
    if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Image must be 1-10 MB");
    String type = file.getContentType();
    if (type == null || !(type.equals("image/jpeg") || type.equals("image/png") || type.equals("image/webp")))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only JPEG, PNG, and WEBP images are allowed");
    if (!hasMatchingImageSignature(file, type))
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File content does not match its declared image type");
    UUID assetId = UUID.randomUUID();
    String safeName = StringUtils.cleanPath(file.getOriginalFilename() == null ? "image" : file.getOriginalFilename());
    if (safeName.contains("..")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid filename");
    Files.createDirectories(uploadDirectory);
    String key = assetId + "-" + safeName.replaceAll("[^a-zA-Z0-9._-]", "_");
    file.transferTo(uploadDirectory.resolve(key));
    jdbc.update("insert into media_assets(id,owner_id,storage_key,original_name,content_type,size_bytes) values(?,?,?,?,?,?)",
      assetId, UUID.fromString(jwt.getSubject()), key, safeName, type, file.getSize());
    return new UploadResponse(assetId, safeName, type, file.getSize());
  }

  private boolean hasMatchingImageSignature(MultipartFile file, String type) throws IOException {
    byte[] header = new byte[12];
    int count;
    try (InputStream input = file.getInputStream()) { count = input.read(header); }
    if ("image/jpeg".equals(type))
      return count >= 3 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF;
    if ("image/png".equals(type))
      return count >= 8 && (header[0] & 0xFF) == 0x89 && header[1] == 0x50 && header[2] == 0x4E && header[3] == 0x47
          && header[4] == 0x0D && header[5] == 0x0A && header[6] == 0x1A && header[7] == 0x0A;
    return count >= 12 && header[0] == 0x52 && header[1] == 0x49 && header[2] == 0x46 && header[3] == 0x46
        && header[8] == 0x57 && header[9] == 0x45 && header[10] == 0x42 && header[11] == 0x50;
  }
  public record UploadResponse(UUID assetId, String filename, String contentType, long sizeBytes) { }
}

