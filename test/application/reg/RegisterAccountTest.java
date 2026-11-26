package application.reg;

import domain.reg.Account;
import domain.reg.FieldError;
import domain.reg.Role;
import technicalservices.persistence.Database;

import java.util.List;

// Checks that a valid registration is stored with its role and that an email can only be used once.
//
// Run from the repository root:
//   javac -d target domain/reg/*.java technical-services/persistence/*.java application/reg/*.java test/application/reg/*.java
//   java -cp target application.reg.RegisterAccountTest
public final class RegisterAccountTest {

    private RegisterAccountTest() {}

    public static void main(String[] args) {
        int initialCount = Database.getInstance().accounts().findAll().size();
        List<FieldError> valid = register("courier", "", "grace@example.com");
        Account grace = Database.getInstance().accounts().findByEmail("grace@example.com");
        check(valid.isEmpty(), "valid registration is accepted, got " + valid);
        check(grace != null && grace.role() == Role.COURIER, "account is stored with its role, got " + grace);
        check(grace.password().matches("correct-horse"), "stored password matches");

        List<FieldError> again = register("customer", "", "grace@example.com");
        check(again.size() == 1 && again.get(0).field().equals("email"), "email cannot be reused, got " + again);
        check(Database.getInstance().accounts().findByEmail("grace@example.com").role() == Role.COURIER,
                "first account is kept");

        List<FieldError> restaurant = register("restaurant", "Boustan", "staff@boustan.com");
        check(restaurant.isEmpty(), "restaurant account is accepted, got " + restaurant);
        check(Database.getInstance().accounts().findByEmail("staff@boustan.com").restaurantName().equals("Boustan"),
                "restaurant name is stored");

        List<FieldError> operator = register("operator", "", "op@example.com");
        check(operator.size() == 1 && operator.get(0).field().equals("role"),
                "operator cannot self-register, got " + operator);
        check(Database.getInstance().accounts().findByEmail("op@example.com") == null, "operator is not stored");

        List<FieldError> invalid = register("customer", "", "not-an-email");
        check(!invalid.isEmpty(), "invalid registration is rejected");
        check(Database.getInstance().accounts().findAll().size() == initialCount + 2,
                "only valid accounts are stored, got " + Database.getInstance().accounts().findAll());

        System.out.println("RegisterAccountTest passed");
    }

    private static List<FieldError> register(String role, String restaurantName, String email) {
        return RegisterAccount.register(role, restaurantName, "Grace", "Hopper", email, "correct-horse", "correct-horse");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
