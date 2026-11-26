package technicalservices.web;

import application.reg.LoginAccount;
import application.reg.RecognizeRole;
import application.reg.SessionManager;
import domain.reg.FieldError;
import domain.reg.Session;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;

import java.util.Collections;
import java.util.List;

// The githungry_session cookie, which carries a SessionManager token
final class SessionCookie {

    static final String NAME = "githungry_session";

    private SessionCookie() {}

    // Null when the request has no session cookie, or more than one
    static String token(HttpServletRequest request) {
        String token = null;
        for (String header : Collections.list(request.getHeaders(HttpHeaders.COOKIE))) {
            for (String cookie : header.split(";")) {
                int separator = cookie.indexOf('=');
                if (separator >= 0 && cookie.substring(0, separator).strip().equals(NAME)) {
                    if (token != null) {
                        return null;
                    }
                    token = cookie.substring(separator + 1).strip();
                }
            }
        }
        return token;
    }

    // The account behind the request's session, or null. Without one the cookie is cleared,
    // and a session whose account no longer exists is invalidated.
    static LoginAccount.Identity authenticatedIdentity(HttpServletRequest request, HttpServletResponse response,
                                                       SessionManager sessions) {
        Session session = sessions.resolve(token(request));
        LoginAccount.Identity identity = RecognizeRole.recognize(session);
        if (identity == null) {
            if (session != null) {
                sessions.invalidate(session.token());
            }
            set(request, response, "");
        }
        return identity;
    }

    // An empty token clears the cookie; otherwise it lasts until the browser closes or the user logs out
    static void set(HttpServletRequest request, HttpServletResponse response, String token) {
        ResponseCookie.ResponseCookieBuilder cookie = ResponseCookie.from(NAME, token)
                .path("/").httpOnly(true).sameSite("Strict").secure(request.isSecure());
        if (token.isEmpty()) {
            cookie.maxAge(0);
        }
        response.setHeader(HttpHeaders.SET_COOKIE, cookie.build().toString());
    }

    static ResponseEntity<ApiResponse> sessionRequired() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(FormEndpoint.JSON)
                .body(ApiResponse.of(List.of(new FieldError("session", "An authenticated session is required."))));
    }
}
