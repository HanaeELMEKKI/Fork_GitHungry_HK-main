package technicalservices.persistence;

import domain.restaurant.Restaurant;

import java.util.List;

// Stores restaurants, with their menus, by name; names are unique.
public interface RestaurantRepository {

    // false when the name is already taken
    boolean add(Restaurant restaurant);

    // null when no restaurant has exactly this name
    Restaurant findByName(String name);

    // false when the stored restaurant is no longer the expected one
    boolean replace(Restaurant expected, Restaurant replacement);

    List<Restaurant> findAll();

    // Removes every restaurant, used by the simulator reset
    void clear();
}
