package technicalservices.persistence;

import domain.reg.Account;
import domain.reg.PasswordHash;
import domain.reg.Role;

// Checks that accounts are stored by email with their role and a hashed password.
//
// Run from the repository root:
//   javac -d target domain/reg/*.java technical-services/persistence/*.java test/technical-services/persistence/*.java
//   java -cp target technicalservices.persistence.AccountRepositoryTest
public final class AccountRepositoryTest {

    private AccountRepositoryTest() {}

    public static void main(String[] args) {
        AccountRepository repository = new InMemoryAccountRepository();
        Account ada = new Account("ada@example.com", Role.CUSTOMER, "Ada", "Lovelace", "",
                PasswordHash.of("correct-horse"));

        check(repository.add(ada), "new account is added");
        check(repository.findByEmail("ada@example.com") == ada, "account is found by email");
        check(repository.findByEmail("nobody@example.com") == null, "unknown email is not found");

        Account sameEmail = new Account("ada@example.com", Role.COURIER, "Ada", "Byron", "",
                PasswordHash.of("another-password"));
        check(!repository.add(sameEmail), "second account with the same email is rejected");
        check(repository.findByEmail("ada@example.com").role() == Role.CUSTOMER, "first account is kept");
        check(repository.findAll().size() == 1, "only one account is stored, got " + repository.findAll());

        PasswordHash stored = ada.password();
        check(!stored.hash().contains("correct-horse"), "plain password is not stored");
        check(stored.matches("correct-horse"), "right password matches");
        check(!stored.matches("wrong-horse"), "wrong password does not match");

        System.out.println("AccountRepositoryTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
