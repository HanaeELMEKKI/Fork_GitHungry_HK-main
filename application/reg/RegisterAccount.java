package application.reg;

import domain.reg.Account;
import domain.reg.AccountValidator;
import domain.reg.FieldError;
import domain.reg.Registration;
import domain.reg.Role;
import technicalservices.persistence.Database;

import java.util.List;
import java.util.Optional;

// Registration use case. A valid registration is stored as a new account.
public final class RegisterAccount {

    private RegisterAccount() {}

    // Empty list means the account was stored with exactly one role.
    public static List<FieldError> register(String role, String restaurantName, String firstName, String lastName,
                                            String email, String password, String confirmPassword) {
        Optional<Role> parsedRole = Role.parse(role);
        if (parsedRole.isEmpty() || !parsedRole.get().canSelfRegister()) {
            return List.of(new FieldError("role", "Choose a role: customer, restaurant, or courier."));
        }
        Registration registration = new Registration(parsedRole.get(), restaurantName, firstName, lastName,
                email, password, confirmPassword);
        List<FieldError> errors = AccountValidator.validateRegistration(registration);
        if (!errors.isEmpty()) {
            return errors;
        }

        boolean added = Database.getInstance().accounts().add(Account.from(registration));
        if (!added) {
            return List.of(new FieldError("email", "An account with this email already exists."));
        }
        return List.of();
    }
}
