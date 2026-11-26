package technicalservices.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Serving ui/ at the site root
@SpringBootTest
@AutoConfigureMockMvc
class StaticFilesControllerTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void rootServesRegisterPage() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/html; charset=utf-8"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(Files.readAllBytes(Path.of("ui/dash/register.html"))));
    }

    @Test
    void imagesAreServedWithTheirType() throws Exception {
        mvc.perform(get("/Images/logo-flower.png"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(Files.readAllBytes(Path.of("ui/dash/Images/logo-flower.png"))));
    }

    @Test
    void headSendsTheTypeAndNoBody() throws Exception {
        mvc.perform(head("/register.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/javascript; charset=utf-8"))
                .andExpect(content().string(""));
    }

    @Test
    void otherMethodsAre405() throws Exception {
        mvc.perform(post("/register.html"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "GET, HEAD"))
                .andExpect(content().string(""));
    }

    @Test
    void missingFileIs404() throws Exception {
        mvc.perform(get("/missing.html")).andExpect(status().isNotFound());
    }

    @Test
    void unknownExtensionIs404() throws Exception {
        mvc.perform(get("/.gitkeep")).andExpect(status().isNotFound());
    }

    @Test
    void pathsOutsideUiAre404() throws Exception {
        Path outside = Path.of("target/escape-test.html");
        Files.createDirectories(outside.getParent());
        Files.writeString(outside, "<p>outside ui</p>");

        mvc.perform(get(URI.create("/%2e%2e/target/escape-test.html"))).andExpect(status().isNotFound());
    }
}
