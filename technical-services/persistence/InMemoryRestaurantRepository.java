package technicalservices.persistence;

import domain.restaurant.Restaurant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class InMemoryRestaurantRepository implements RestaurantRepository {

    private final Map<String, Restaurant> restaurantsByName = new LinkedHashMap<>();

    @Override
    public synchronized boolean add(Restaurant restaurant) {
        return restaurantsByName.putIfAbsent(restaurant.name(), restaurant) == null;
    }

    @Override
    public synchronized Restaurant findByName(String name) {
        return restaurantsByName.get(name);
    }

    @Override
    public synchronized boolean replace(Restaurant expected, Restaurant replacement) {
        if (!expected.name().equals(replacement.name())) {
            throw new IllegalArgumentException("A restaurant cannot be renamed.");
        }
        return restaurantsByName.replace(expected.name(), expected, replacement);
    }

    @Override
    public synchronized List<Restaurant> findAll() {
        return List.copyOf(restaurantsByName.values());
    }

    @Override
    public synchronized void clear() {
        restaurantsByName.clear();
    }
}
