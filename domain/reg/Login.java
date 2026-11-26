package domain.reg;

import java.util.Locale;

public record Login(String identifier, String password) {

    public Login {
        identifier = AccountValidator.trim(identifier).toLowerCase(Locale.ROOT);
        password = password == null ? "" : password;
    }

    // Keeps the raw password out of logs
    @Override
    public String toString() {
        return "Login[identifier=" + identifier + "]";
    }
}
