package technicalservices.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

// Request and response handling shared by the POST endpoints that take an application/x-www-form-urlencoded body
final class FormEndpoint {

    static final int MAX_BODY_BYTES = 16 * 1024;
    static final MediaType JSON = MediaType.parseMediaType("application/json; charset=utf-8");

    private FormEndpoint() {}

    // 413 when the body is larger than MAX_BODY_BYTES, 400 when form throws IllegalArgumentException
    // (the body is not valid form encoding), otherwise 200 with form's result as JSON.
    // The body is read from the raw stream so Spring and the servlet container never parse it as parameters.
    static <T> ResponseEntity<T> handle(HttpServletRequest request, Function<String, T> form) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        }

        T response;
        try {
            response = form.apply(new String(body, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok().contentType(JSON).body(response);
    }

    static ResponseEntity<Void> methodNotAllowed() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "POST").build();
    }

    // application/x-www-form-urlencoded; every value of a repeated key is kept, in order.
    // Throws IllegalArgumentException when the body is not valid form encoding.
    static Map<String, List<String>> parse(String body) {
        Map<String, List<String>> form = new HashMap<>();
        if (body.isEmpty()) {
            return form;
        }
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            form.computeIfAbsent(key, k -> new ArrayList<>()).add(value);
        }
        return form;
    }

    // First value of key, or orElse when the key is absent
    static String first(Map<String, List<String>> form, String key, String orElse) {
        List<String> values = form.get(key);
        return values == null ? orElse : values.get(0);
    }
}
