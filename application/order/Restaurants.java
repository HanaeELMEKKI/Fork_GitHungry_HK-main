package application.order;

import domain.restaurant.Restaurant;
import technicalservices.persistence.Database;

// Looks up restaurants in the database by exact name
final class Restaurants {

    private Restaurants() {}

    // null when no restaurant has exactly this name
    static Restaurant find(String name) {
        return Database.getInstance().restaurants().findByName(name);
    }
}
