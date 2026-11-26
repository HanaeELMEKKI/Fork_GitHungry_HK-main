package domain.reg;

import java.util.Locale;
import java.util.Objects;

// Holds exactly one role; it cannot be built without one
public record Registration(Role role, String restaurantName, String firstName, String lastName,
                           String email, String password, String confirmPassword) {

    public Registration {
        Objects.requireNonNull(role, "role");
        restaurantName = AccountValidator.trim(restaurantName);
        firstName = AccountValidator.trim(firstName);
        lastName = AccountValidator.trim(lastName);
        email = AccountValidator.trim(email).toLowerCase(Locale.ROOT);
        password = password == null ? "" : password;
        confirmPassword = confirmPassword == null ? "" : confirmPassword;
    }

    // Keeps the raw password out of logs
    @Override
    public String toString() {
        return "Registration[role=" + role + ", email=" + email + "]";
    }
}
