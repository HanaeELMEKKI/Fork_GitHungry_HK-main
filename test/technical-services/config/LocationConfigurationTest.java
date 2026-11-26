package technicalservices.config;

import application.delivery.ViewDeliveryMapData;
import application.order.ViewRestaurantLocations;
import domain.common.Location;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.delivery.DispatchQueue;
import domain.reg.Account;
import domain.reg.Registration;
import domain.reg.Role;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.Database;
import technicalservices.persistence.InMemoryAccountRepository;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryOrderRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

// Run from the repository root: python test/run_tests.py
public final class LocationConfigurationTest {
    private static final Path CONFIG = Path.of("technical-services/config/seed.properties");
    private static final Account EXISTING = Account.from(new Registration(Role.CUSTOMER, "", "Existing", "User",
            "existing@example.com", "test-password-343", "test-password-343"));

    private LocationConfigurationTest() {}

    public static void main(String[] args) throws Exception {
        loadsConfiguredLocations();
        validatesLocationsBeforeWriting();
        restoresLocationsOnReset();
        System.out.println("LocationConfigurationTest passed");
    }

    private static void loadsConfiguredLocations() throws Exception {
        Fixture fixture = new Fixture();
        CustomerLocations customers = SeedDataLoader.load(CONFIG, fixture.accounts, fixture.restaurants, fixture.couriers);
        Properties properties = configuration();
        check(fixture.accounts.findAll().size() == 5 && fixture.restaurants.findAll().size() == 3
                && fixture.couriers.findAll().size() == 2, "original seed counts are preserved");
        check(customers.byEmail().equals(Map.of("customer@demo.example", new Location(45.5000, -73.5750))),
                "customer coordinates match the demo configuration");
        check(customers.findByEmail(" CUSTOMER@DEMO.EXAMPLE ").equals(new Location(45.5000, -73.5750)),
                "customer lookup uses normalized account identity");
        check(customers.findByEmail("unknown@example.com") == null
                && customers.findByEmail("courier@demo.example") == null, "unconfigured accounts have no customer location");
        try {
            customers.byEmail().clear();
            throw new AssertionError("customer locations must be immutable");
        } catch (UnsupportedOperationException expected) {
            check(customers.byEmail().size() == 1, "rejected mutation preserves customer locations");
        }
        Map<String, Location> source = new HashMap<>(customers.byEmail());
        CustomerLocations snapshot = new CustomerLocations(source);
        source.clear();
        check(snapshot.equals(customers), "configuration defensively copies its input map");

        var restaurantMap = new ViewRestaurantLocations(fixture.restaurants).view();
        for (int i = 1; i <= 3; i++) {
            String prefix = "restaurant." + i + ".";
            Restaurant restaurant = fixture.restaurants.findByName(properties.getProperty(prefix + "name"));
            check(restaurant.location().equals(configuredLocation(properties, prefix)), "all restaurant coordinates load");
            check(restaurant.status().name().equals(properties.getProperty(prefix + "status")), "restaurant status is preserved");
            check(restaurantMap.stream().anyMatch(marker -> marker.restaurantId().equals(restaurant.name())
                    && marker.latitude() == restaurant.location().latitude()
                    && marker.longitude() == restaurant.location().longitude()), "restaurant map reads stored coordinates");
        }
        var courierMap = new ViewDeliveryMapData(fixture.couriers, new DispatchQueue(), new InMemoryOrderRepository()).view();
        for (int i = 1; i <= 2; i++) {
            String prefix = "courier." + i + ".";
            CourierProfile courier = fixture.couriers.findByAccountEmail(properties.getProperty(prefix + "accountEmail"));
            check(courier.location().equals(configuredLocation(properties, prefix)), "all courier coordinates load");
            check(fixture.accounts.findByEmail(courier.courierId()).role() == Role.COURIER, "courier references its account");
            check(courierMap.couriers().stream().anyMatch(marker -> marker.courierId().equals(courier.courierId())
                    && marker.latitude() == courier.location().latitude()
                    && marker.longitude() == courier.location().longitude()), "courier map reads stored coordinates");
        }

        // A different valid configuration proves that locations are read, rather than hardcoded.
        properties.setProperty("account.1.latitude", "-90");
        properties.setProperty("account.1.longitude", "180");
        properties.setProperty("restaurant.1.latitude", "90");
        properties.setProperty("restaurant.1.longitude", "-180");
        properties.setProperty("courier.1.latitude", "0");
        properties.setProperty("courier.1.longitude", "0");
        properties.setProperty("courier.1.state", "OFFLINE");
        properties.setProperty("account.1.email", " Another.Customer@Example.com ");
        Path file = temporaryConfiguration(properties);
        try {
            Fixture changed = new Fixture();
            CustomerLocations changedCustomers = SeedDataLoader.load(file, changed.accounts, changed.restaurants, changed.couriers);
            check(changedCustomers.findByEmail("another.customer@example.com").equals(new Location(-90, 180)),
                    "customer identity and boundary coordinates come from config");
            check(changed.restaurants.findByName("Boustan").location().equals(new Location(90, -180)),
                    "restaurant boundary coordinates come from config");
            CourierProfile courier = changed.couriers.findByAccountEmail("courier@demo.example");
            check(courier.location().equals(new Location(0, 0)) && courier.state() == CourierState.OFFLINE,
                    "courier location and initial state come from config");
        } finally {
            Files.delete(file);
        }
    }

    private static void validatesLocationsBeforeWriting() throws Exception {
        for (String prefix : List.of("restaurant.1.", "courier.1.", "account.1.")) {
            for (String axis : List.of("latitude", "longitude")) {
                for (String invalid : new String[] {null, "", "   ", "north", "NaN", "Infinity", "-Infinity",
                        axis.equals("latitude") ? "90.0001" : "180.0001",
                        axis.equals("latitude") ? "-90.0001" : "-180.0001"}) {
                    Properties properties = configuration();
                    if (invalid == null) properties.remove(prefix + axis);
                    else properties.setProperty(prefix + axis, invalid);
                    reject(properties, prefix + "location");
                }
            }
            Properties missingBoth = configuration();
            missingBoth.remove(prefix + "latitude");
            missingBoth.remove(prefix + "longitude");
            reject(missingBoth, prefix + "location");
        }
        for (String email : List.of("unknown@example.com", "customer@demo.example", "operator@demo.example")) {
            Properties properties = configuration();
            properties.setProperty("courier.1.accountEmail", email);
            reject(properties, "courier.1.accountEmail");
        }
        Properties duplicateCourier = configuration();
        duplicateCourier.setProperty("courier.2.accountEmail", " COURIER@DEMO.EXAMPLE ");
        reject(duplicateCourier, "courier.2.accountEmail");
        Properties duplicateCustomer = configuration();
        duplicateCustomer.setProperty("account.5.email", " CUSTOMER@DEMO.EXAMPLE ");
        reject(duplicateCustomer, "account.5.email");
        for (String prefix : List.of("account.2.", "account.3.", "account.5.", "account.6.")) {
            Properties properties = configuration();
            properties.setProperty(prefix + "latitude", "45.5");
            properties.setProperty(prefix + "longitude", "-73.5");
            reject(properties, prefix);
        }
        for (String key : List.of("restaurants.count", "couriers.count", "accounts.count")) {
            Properties properties = configuration();
            properties.setProperty(key, "0");
            reject(properties, key);
        }
    }

    private static void reject(Properties properties, String errorKey) throws Exception {
        Fixture fixture = new Fixture();
        fixture.accounts.add(EXISTING);
        Restaurant restaurant = new Restaurant("Existing", RestaurantStatus.OPEN, List.of());
        CourierProfile courier = new CourierProfile("existing-courier@example.com", new Location(0, 0), CourierState.IDLE);
        fixture.restaurants.add(restaurant);
        fixture.couriers.add(courier);
        Path file = temporaryConfiguration(properties);
        try {
            try {
                SeedDataLoader.load(file, fixture.accounts, fixture.restaurants, fixture.couriers);
                throw new AssertionError("Invalid seed accepted: " + errorKey);
            } catch (IllegalArgumentException expected) {
                check(expected.getMessage().contains(errorKey), "configuration error identifies " + errorKey);
                for (int i = 1; i <= 5; i++) {
                    check(!expected.getMessage().contains(properties.getProperty("account." + i + ".password")),
                            "configuration errors do not expose passwords");
                }
            }
            check(fixture.accounts.findAll().equals(List.of(EXISTING))
                    && fixture.restaurants.findAll().equals(List.of(restaurant))
                    && fixture.couriers.findAll().equals(List.of(courier)), "invalid configuration preserves all existing data");
        } finally {
            Files.delete(file);
        }
    }

    private static void restoresLocationsOnReset() {
        Database database = Database.getInstance();
        List<Restaurant> restaurants = database.restaurants().findAll();
        List<CourierProfile> couriers = database.couriers().findAll();
        CustomerLocations customers = database.customerLocations();
        var pricing = database.pricing();
        try {
            Restaurant original = restaurants.getFirst();
            check(database.restaurants().replace(original, new Restaurant(original.name(), original.status(),
                    original.items(), new Location(0, 0))), "restaurant location changed for reset test");
            CourierProfile courier = couriers.getFirst();
            check(database.couriers().replace(courier, courier.goOffDuty().courier().withLocation(new Location(0, 0))),
                    "courier location and duty state changed for reset test");
            for (int i = 0; i < 2; i++) {
                database.reset();
                check(Database.getInstance() == database, "reset keeps the shared singleton");
                check(database.restaurants().findAll().equals(restaurants), "reset restores restaurant locations, menus and status");
                check(database.couriers().findAll().equals(couriers), "reset restores courier locations and states without duplicates");
                check(database.customerLocations().equals(customers) && database.customerLocations() != customers,
                        "reset reloads immutable customer seed configuration without duplicates");
                check(database.accounts().findAll().size() == 5
                        && database.accounts().findByEmail("customer@demo.example").role() == Role.CUSTOMER,
                        "reset restores seeded accounts");
                check(database.pricing() == pricing, "reset leaves existing pricing configuration unchanged");
            }
        } finally {
            database.reset();
        }
    }

    private static Location configuredLocation(Properties properties, String prefix) {
        return new Location(Double.parseDouble(properties.getProperty(prefix + "latitude")),
                Double.parseDouble(properties.getProperty(prefix + "longitude")));
    }

    private static Properties configuration() throws Exception {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(CONFIG, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static Path temporaryConfiguration(Properties properties) throws Exception {
        Path file = Files.createTempFile("githungry-location-seed-", ".properties");
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            properties.store(writer, "Temporary location configuration test");
        }
        return file;
    }

    private static final class Fixture {
        private final InMemoryAccountRepository accounts = new InMemoryAccountRepository();
        private final InMemoryRestaurantRepository restaurants = new InMemoryRestaurantRepository();
        private final InMemoryCourierRepository couriers = new InMemoryCourierRepository();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
