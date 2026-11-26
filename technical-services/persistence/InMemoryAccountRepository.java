package technicalservices.persistence;

import domain.reg.Account;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class InMemoryAccountRepository implements AccountRepository {

    private final Map<String, Account> accountsByEmail = new LinkedHashMap<>();

    @Override
    public synchronized boolean add(Account account) {
        return accountsByEmail.putIfAbsent(account.email(), account) == null;
    }

    @Override
    public synchronized Account findByEmail(String email) {
        return accountsByEmail.get(email);
    }

    @Override
    public synchronized List<Account> findAll() {
        return List.copyOf(accountsByEmail.values());
    }

    @Override
    public synchronized void clear() {
        accountsByEmail.clear();
    }
}
