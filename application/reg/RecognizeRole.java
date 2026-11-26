package application.reg;

import domain.reg.Account;
import domain.reg.Session;
import technicalservices.persistence.Database;

public final class RecognizeRole {

    private RecognizeRole() {}

    public static LoginAccount.Identity recognize(Session session) {
        if (session == null) {
            return null;
        }
        Account account = Database.getInstance().accounts().findByEmail(session.email());
        if (account == null) {
            return null;
        }
        return new LoginAccount.Identity(account.email(), account.role(), account.restaurantName());
    }
}
