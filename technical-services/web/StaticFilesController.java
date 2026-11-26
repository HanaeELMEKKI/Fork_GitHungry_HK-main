package technicalservices.web;

import application.reg.SessionManager;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Serves the ui/ folder at the site root; / is ui/register.html. The more specific /api mappings take precedence.
// Pages other than login and registration need a session; without one the browser is sent to the login page.
// ui/ is read from the working directory, so the server must be started from the repository root.
@RestController
class StaticFilesController {

    private static final Map<String, String> CONTENT_TYPES = Map.of(
            "html", "text/html; charset=utf-8",
            "css", "text/css; charset=utf-8",
            "js", "text/javascript; charset=utf-8",
            "png", "image/png",
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "svg", "image/svg+xml");

    private final Path uiRoot = Path.of("ui", "dash").toAbsolutePath().normalize();
    private final List<Path> publicPages = List.of(uiRoot.resolve("login.html"), uiRoot.resolve("register.html"));
    private final SessionManager sessions;

    StaticFilesController(SessionManager sessions) {
        this.sessions = sessions;
        if (!Files.isDirectory(uiRoot)) {
            throw new IllegalStateException("ui folder not found at " + uiRoot + "; run from the repository root.");
        }
    }

    // Writes to the response directly so Spring's message converters add no headers of their own
    @RequestMapping(path = "/**", method = {RequestMethod.GET, RequestMethod.HEAD})
    void serve(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        if (path.equals("/")) {
            path = "/register.html";
        }

        // Resolve inside ui/ and refuse anything that escapes it
        Path file;
        try {
            file = uiRoot.resolve(path.substring(1)).normalize();
        } catch (InvalidPathException e) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String type = CONTENT_TYPES.get(extension(file));
        if (!file.startsWith(uiRoot) || !Files.isRegularFile(file) || type == null) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        if (extension(file).equals("html") && !publicPages.contains(file)
                && SessionCookie.authenticatedIdentity(request, response, sessions) == null) {
            response.setStatus(HttpServletResponse.SC_SEE_OTHER);
            response.setHeader(HttpHeaders.LOCATION, "/login.html");
            return;
        }

        byte[] bytes = Files.readAllBytes(file);
        response.setContentType(type);
        response.setContentLength(bytes.length);
        if (request.getMethod().equals("GET")) {
            response.getOutputStream().write(bytes);
        }
    }

    @RequestMapping(path = "/**", method = {RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH,
            RequestMethod.DELETE, RequestMethod.OPTIONS})
    ResponseEntity<Void> otherMethods() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "GET, HEAD").build();
    }

    private static String extension(Path file) {
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
