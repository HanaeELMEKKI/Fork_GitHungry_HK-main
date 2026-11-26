package technicalservices.persistence;

import domain.delivery.CourierProfile;

import java.util.List;

// Stores delivery profiles by their corresponding REG account email.
public interface CourierRepository {

    boolean add(CourierProfile profile);

    boolean replace(CourierProfile expected, CourierProfile replacement);

    CourierProfile findByAccountEmail(String accountEmail);

    List<CourierProfile> findAll();

    List<CourierProfile> findIdle();

    // Removes every courier profile, used by the simulator reset
    void clear();
}
