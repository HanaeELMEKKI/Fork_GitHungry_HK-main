package application.reg;

import domain.reg.Account;
import domain.reg.AccountValidator;
import domain.reg.FieldError;
import domain.reg.Login;
import domain.reg.Role;
import technicalservices.persistence.Database;

import java.util.List;

public final class LoginAccount {

    private LoginAccount() {}

    public record Identity(String email, Role role, String restaurantName) {}

    public record Result(Identity identity, List<FieldError> errors) {}

    public static Result login(String identifier, String password) {
        Login login = new Login(identifier, password);
        List<FieldError> errors = AccountValidator.validateLogin(login);
        if (!errors.isEmpty()) {
            return new Result(null, errors);
        }

        Account account = Database.getInstance().accounts().findByEmail(login.identifier());
        if (account == null || !account.password().matches(login.password())) {
            return new Result(null, List.of(
                    new FieldError("credentials", "Invalid email or password.")));
        }

        Identity identity = new Identity(account.email(), account.role(), account.restaurantName());
        return new Result(identity, List.of());
    }
}
