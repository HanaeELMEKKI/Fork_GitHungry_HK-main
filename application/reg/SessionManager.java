package application.reg;

import domain.reg.Session;
import technicalservices.persistence.SessionRepository;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

public final class SessionManager {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final SessionRepository repository;

    public SessionManager(SessionRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public Session create(String email) {
        Session session;
        do {
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            session = new Session(token, email);
        } while (!repository.add(session));
        return session;
    }

    public Session resolve(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return repository.findByToken(token);
    }

    public void invalidate(String token) {
        if (token != null) {
            repository.remove(token);
        }
    }
}
