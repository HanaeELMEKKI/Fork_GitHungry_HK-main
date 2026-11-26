package technicalservices.web;

import application.reg.RegisterAccount;
import domain.reg.FieldError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Map;

// POST /api/register, sent by ui/register.js
@RestController
class RegistrationController {

    @PostMapping("/api/register")
    ResponseEntity<ApiResponse> register(HttpServletRequest request) throws IOException {
        return FormEndpoint.handle(request, body -> ApiResponse.of(registerForm(body)));
    }

    @RequestMapping(path = "/api/register", method = {RequestMethod.GET, RequestMethod.HEAD, RequestMethod.PUT,
            RequestMethod.PATCH, RequestMethod.DELETE, RequestMethod.OPTIONS})
    ResponseEntity<Void> otherMethods() {
        return FormEndpoint.methodNotAllowed();
    }

    // The first value wins when a key repeats, except role: an account has exactly one, so a repeat is an error.
    // Throws IllegalArgumentException when the body is not valid form encoding.
    static List<FieldError> registerForm(String body) {
        Map<String, List<String>> form = FormEndpoint.parse(body);
        if (form.getOrDefault("role", List.of()).size() > 1) {
            return List.of(new FieldError("role", "An account must have exactly one role."));
        }

        // Keys are the input ids in register.html
        return RegisterAccount.register(
                FormEndpoint.first(form, "role", null),
                FormEndpoint.first(form, "restaurant-name", null),
                FormEndpoint.first(form, "first-name", null),
                FormEndpoint.first(form, "last-name", null),
                FormEndpoint.first(form, "email", null),
                FormEndpoint.first(form, "password", null),
                FormEndpoint.first(form, "confirm", null));
    }
}
