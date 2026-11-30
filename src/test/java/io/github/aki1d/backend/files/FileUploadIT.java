package io.github.aki1d.backend.files;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.support.IntegrationTest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FileUploadIT extends IntegrationTest {

  private static final byte[] PNG = {
    (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'
  };

  @Test
  void ownerCanUploadAndDownloadAFile() throws Exception {
    TestUser owner = newUser();

    String created =
        mvc.perform(
                owner.authorize(
                    multipart("/api/v1/files")
                        .file(
                            new MockMultipartFile("file", "../../holiday.exe", "text/html", PNG))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.contentType").value("image/png"))
            .andExpect(jsonPath("$.name").value("holiday.png"))
            .andExpect(jsonPath("$.size").value(PNG.length))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String id = JsonPath.read(created, "$.id");

    mvc.perform(owner.authorize(get("/api/v1/files/" + id)))
        .andExpect(status().isOk())
        .andExpect(content().bytes(PNG))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("Content-Disposition", containsString("attachment")));
  }

  @Test
  void otherUsersCannotDownloadTheFile() throws Exception {
    TestUser owner = newUser();
    String created =
        mvc.perform(
                owner.authorize(
                    multipart("/api/v1/files")
                        .file(new MockMultipartFile("file", "a.png", "image/png", PNG))))
            .andReturn()
            .getResponse()
            .getContentAsString();

    mvc.perform(newUser().authorize(get("/api/v1/files/" + JsonPath.read(created, "$.id"))))
        .andExpect(status().isNotFound());
  }

  @Test
  void rejectsContentThatIsNotAnAcceptedTypeWhateverItClaims() throws Exception {
    byte[] html = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);

    mvc.perform(
            newUser()
                .authorize(
                    multipart("/api/v1/files")
                        .file(new MockMultipartFile("file", "photo.png", "image/png", html))))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(jsonPath("$.code").value("unsupported-file-type"));
  }

  @Test
  void rejectsEmptyUploads() throws Exception {
    mvc.perform(
            newUser()
                .authorize(
                    multipart("/api/v1/files")
                        .file(new MockMultipartFile("file", "a.png", "image/png", new byte[0]))))
        .andExpect(status().isBadRequest());
  }
}
