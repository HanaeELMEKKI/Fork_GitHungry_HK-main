package application.order;

import domain.common.Location;
import application.restaurant.ChangeRestaurantStatus;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import org.junit.jupiter.api.Test;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ViewRestaurantLocationsTest {

    @Test
    void pauseAndReopenKeepTheRestaurantLocatedInEveryMapSnapshot() {
        var restaurants = new InMemoryRestaurantRepository();
        restaurants.add(new Restaurant("Map Cafe", RestaurantStatus.OPEN, List.of(), new Location(45.5, -73.6)));
        var service = new ChangeRestaurantStatus(restaurants);
        var map = new ViewRestaurantLocations(restaurants);
        for (String state : List.of("PAUSED", "OPEN", "PAUSED", "OPEN")) {
            var result = state.equals("PAUSED") ? service.pause("Map Cafe") : service.reopen("Map Cafe");
            assertEquals(List.of(), result.errors());
            assertEquals(List.of(new ViewRestaurantLocations.RestaurantLocation("Map Cafe", "Map Cafe", state, 45.5, -73.6)), map.view());
        }
        assertEquals(1, restaurants.findAll().size());
    }

    @Test
    void returnsRestaurantDataFromTheAuthoritativeRepositoryWithoutMutation() {
        InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
        Restaurant restaurant = new Restaurant("Map Cafe", RestaurantStatus.OPEN,
                List.of(new MenuItem("coffee", "Coffee", 250, MenuItemStatus.AVAILABLE)), new Location(45.5, -73.6));
        restaurants.add(restaurant);

        List<ViewRestaurantLocations.RestaurantLocation> snapshot = new ViewRestaurantLocations(restaurants).view();

        assertEquals(List.of(new ViewRestaurantLocations.RestaurantLocation("Map Cafe", "Map Cafe", "OPEN", 45.5, -73.6)), snapshot);
        assertEquals(restaurant, restaurants.findByName("Map Cafe"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.clear());
    }

    @Test
    void handlesAnEmptyRestaurantRepository() {
        List<ViewRestaurantLocations.RestaurantLocation> snapshot = new ViewRestaurantLocations(new InMemoryRestaurantRepository()).view();

        assertEquals(List.of(), snapshot);
    }

    @Test
    void reflectsRepositoryChangesInTheNextRead() {
        InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
        ViewRestaurantLocations mapData = new ViewRestaurantLocations(restaurants);

        assertEquals(List.of(), mapData.view());
        restaurants.add(new Restaurant("Later Cafe", RestaurantStatus.PAUSED, List.of()));

        assertEquals(List.of(new ViewRestaurantLocations.RestaurantLocation("Later Cafe", "Later Cafe", "PAUSED", null, null)),
                mapData.view());
    }
}
