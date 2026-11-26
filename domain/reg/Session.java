package domain.reg;

import java.util.Objects;

public record Session(String token, String email) {

    public Session {
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(email, "email");
        if (token.isBlank() || email.isBlank()) {
            throw new IllegalArgumentException("Session token and email are required.");
        }
    }

    @Override
    public String toString() {
        return "Session[email=" + email + "]";
    }
}
