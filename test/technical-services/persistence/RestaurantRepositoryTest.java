package technicalservices.persistence;

import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;

import java.util.List;

// Checks that restaurants are stored by name with their menu items, prices and availability.
//
// Run from the repository root:
//   javac -d target domain/reg/*.java domain/restaurant/*.java technical-services/persistence/*.java test/technical-services/persistence/*.java
//   java -cp target technicalservices.persistence.RestaurantRepositoryTest
public final class RestaurantRepositoryTest {

    private RestaurantRepositoryTest() {}

    public static void main(String[] args) {
        RestaurantRepository repository = new InMemoryRestaurantRepository();
        MenuItem pita = new MenuItem("bei-pita", "Chicken Pita", 1129, MenuItemStatus.AVAILABLE);
        MenuItem plate = new MenuItem("bei-plate", "Chicken Plate", 1699, MenuItemStatus.SOLD_OUT);
        Restaurant bei = new Restaurant("Bei", RestaurantStatus.OPEN, List.of(pita, plate));

        check(repository.add(bei), "new restaurant is added");
        check(repository.findByName("Bei") == bei, "restaurant is found by name");
        check(repository.findByName("bei") == null, "names are matched exactly");
        check(!repository.add(new Restaurant("Bei", RestaurantStatus.CLOSED, List.of())),
                "second restaurant with the same name is rejected");
        check(repository.findAll().size() == 1, "only one restaurant is stored, got " + repository.findAll());

        Restaurant stored = repository.findByName("Bei");
        check(stored.items().get(0).priceCents() == 1129, "price is stored");
        check(!stored.items().get(0).soldOut() && stored.items().get(1).soldOut(), "availability is stored");

        Restaurant paused = new Restaurant("Bei", RestaurantStatus.PAUSED, stored.items());
        check(repository.replace(stored, paused), "stored restaurant can be replaced");
        check(!repository.replace(stored, bei), "stale copy cannot overwrite the newer one");
        check(repository.findByName("Bei").status() == RestaurantStatus.PAUSED, "newer copy is kept");

        check(throwsOnCreate(() -> new MenuItem("", "Fries", 499, MenuItemStatus.AVAILABLE)), "id is required");
        check(throwsOnCreate(() -> new MenuItem("fries", " ", 499, MenuItemStatus.AVAILABLE)), "name is required");
        check(throwsOnCreate(() -> new MenuItem("fries", "Fries", -1, MenuItemStatus.AVAILABLE)),
                "negative price is rejected");

        Restaurant boustan = Database.getInstance().restaurants().findByName("Boustan");
        check(boustan != null && boustan.status() == RestaurantStatus.OPEN, "database starts with Boustan open");
        check(Database.getInstance().restaurants().findByName("Paused Grill").status() == RestaurantStatus.PAUSED,
                "database starts with a paused restaurant");

        System.out.println("RestaurantRepositoryTest passed");
    }

    private static boolean throwsOnCreate(Runnable create) {
        try {
            create.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
