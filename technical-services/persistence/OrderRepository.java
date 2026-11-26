package technicalservices.persistence;

import domain.order.Order;
import java.util.List;

// Stores orders; callers lock this repository for compound read-and-update operations.
public interface OrderRepository {
    long nextId();
    void save(Order order);
    Order findById(long id);
    boolean replace(Order expected, Order replacement);
    List<Order> findByRestaurant(String restaurantName);

    // Removes every order and starts the ids again from 1, used by the simulator reset
    void clear();
}
