package technicalservices.persistence;

import domain.reg.Session;

public interface SessionRepository {
    boolean add(Session session);
    Session findByToken(String token);
    void remove(String token);
}
