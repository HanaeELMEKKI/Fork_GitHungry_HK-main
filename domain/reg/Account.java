package domain.reg;

import java.util.Objects;

// A stored user account. It always holds exactly one role.
public record Account(String email, Role role, String firstName, String lastName, String restaurantName,
                      PasswordHash password) {

    public Account {
        Objects.requireNonNull(email, "email");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(password, "password");
    }

    // Call only after AccountValidator has accepted the registration
    public static Account from(Registration registration) {
        return new Account(registration.email(), registration.role(), registration.firstName(),
                registration.lastName(), registration.restaurantName(), PasswordHash.of(registration.password()));
    }
}
