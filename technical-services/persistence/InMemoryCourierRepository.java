package technicalservices.persistence;

import domain.delivery.CourierProfile;
import domain.delivery.CourierState;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class InMemoryCourierRepository implements CourierRepository {

    private final Map<String, CourierProfile> profilesByAccountEmail = new LinkedHashMap<>();

    @Override
    public synchronized boolean add(CourierProfile profile) {
        Objects.requireNonNull(profile, "profile");
        return profilesByAccountEmail.putIfAbsent(profile.accountEmail(), profile) == null;
    }

    @Override
    public synchronized CourierProfile findByAccountEmail(String accountEmail) {
        return profilesByAccountEmail.get(accountEmail);
    }

    @Override
    public synchronized boolean replace(CourierProfile expected, CourierProfile replacement) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(replacement, "replacement");
        expected.requireSameCourier(replacement);
        if (!expected.equals(profilesByAccountEmail.get(expected.accountEmail()))) return false;
        profilesByAccountEmail.put(expected.accountEmail(), expected.recordUpdate(replacement));
        return true;
    }

    @Override
    public synchronized List<CourierProfile> findAll() {
        return List.copyOf(profilesByAccountEmail.values());
    }

    @Override
    public synchronized List<CourierProfile> findIdle() {
        return profilesByAccountEmail.values().stream()
                .filter(profile -> profile.state() == CourierState.IDLE).toList();
    }

    @Override
    public synchronized void clear() {
        profilesByAccountEmail.clear();
    }
}
