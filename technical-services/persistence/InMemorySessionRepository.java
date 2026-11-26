package technicalservices.persistence;

import domain.reg.Session;

import java.util.HashMap;
import java.util.Map;

public final class InMemorySessionRepository implements SessionRepository {

    private final Map<String, Session> sessionsByToken = new HashMap<>();

    @Override
    public synchronized boolean add(Session session) {
        return sessionsByToken.putIfAbsent(session.token(), session) == null;
    }

    @Override
    public synchronized Session findByToken(String token) {
        return sessionsByToken.get(token);
    }

    @Override
    public synchronized void remove(String token) {
        sessionsByToken.remove(token);
    }
}
