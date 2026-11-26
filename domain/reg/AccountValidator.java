package domain.reg;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// Server-side checks for account input. Call before storing or looking up an account.
public final class AccountValidator {

    static final int NAME_MAX = 50;
    static final int RESTAURANT_NAME_MAX = 100;
    static final int EMAIL_MAX = 254;
    static final int PASSWORD_MIN = 8;

    // Starts with a letter; then letters, spaces, apostrophes, hyphens or periods
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{M}][\\p{L}\\p{M} '\\u2019.-]*");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,30}");

    private AccountValidator() {}

    // Field keys match the input ids in register.html and login.html
    public static List<FieldError> validateRegistration(Registration r) {
        List<FieldError> errors = new ArrayList<>();

        if (r.role() == Role.RESTAURANT) {
            if (r.restaurantName().isEmpty()) {
                errors.add(new FieldError("restaurant-name", "Restaurant name is required."));
            } else if (r.restaurantName().length() > RESTAURANT_NAME_MAX) {
                errors.add(new FieldError("restaurant-name", "Restaurant name must be at most " + RESTAURANT_NAME_MAX + " characters."));
            }
        } else if (!r.restaurantName().isEmpty()) {
            errors.add(new FieldError("restaurant-name", "Restaurant name is only for restaurant accounts."));
        }

        checkName(errors, "first-name", "First name", r.firstName());
        checkName(errors, "last-name", "Last name", r.lastName());

        if (r.email().isEmpty()) {
            errors.add(new FieldError("email", "Email is required."));
        } else if (!isEmail(r.email())) {
            errors.add(new FieldError("email", "Enter a valid email address."));
        }

        if (r.password().isBlank()) {
            errors.add(new FieldError("password", "Password is required."));
        } else if (r.password().length() < PASSWORD_MIN) {
            errors.add(new FieldError("password", "Password must be at least " + PASSWORD_MIN + " characters."));
        }

        if (r.confirmPassword().isBlank()) {
            errors.add(new FieldError("confirm", "Confirm your password."));
        } else if (!r.confirmPassword().equals(r.password())) {
            errors.add(new FieldError("confirm", "Passwords do not match."));
        }

        return errors;
    }

    public static List<FieldError> validateLogin(Login login) {
        List<FieldError> errors = new ArrayList<>();

        if (login.identifier().isEmpty()) {
            errors.add(new FieldError("identifier", "Email or username is required."));
        } else if (!isEmail(login.identifier()) && !USERNAME.matcher(login.identifier()).matches()) {
            errors.add(new FieldError("identifier", "Enter a valid email or username."));
        }

        if (login.password().isBlank()) {
            errors.add(new FieldError("password", "Password is required."));
        }

        return errors;
    }

    static String trim(String value) {
        return value == null ? "" : value.strip();
    }

    private static boolean isEmail(String value) {
        return value.length() <= EMAIL_MAX && EMAIL.matcher(value).matches();
    }

    private static void checkName(List<FieldError> errors, String field, String label, String value) {
        if (value.isEmpty()) {
            errors.add(new FieldError(field, label + " is required."));
        } else if (value.length() > NAME_MAX) {
            errors.add(new FieldError(field, label + " must be at most " + NAME_MAX + " characters."));
        } else if (!NAME.matcher(value).matches()) {
            errors.add(new FieldError(field, label + " can only contain letters, spaces, apostrophes, hyphens, and periods."));
        }
    }
}
