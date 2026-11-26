package technicalservices.persistence;

import domain.reg.Account;

import java.util.List;

// Stores accounts by email; an email can belong to only one account.
public interface AccountRepository {

    // false when the email is already taken
    boolean add(Account account);

    // null when no account has this email
    Account findByEmail(String email);

    List<Account> findAll();

    // Removes every account, used by the simulator reset
    void clear();
}
