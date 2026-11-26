package technicalservices.config;

import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.reg.Account;
import domain.reg.Role;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.AccountRepository;
import technicalservices.persistence.Database;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.InMemoryAccountRepository;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.InMemoryRestaurantRepository;
import technicalservices.persistence.RestaurantRepository;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

// Run from the repository root: python test/run_tests.py
public final class SeedDataLoaderTest {

    private static final Path CONFIG = Path.of("technical-services/config/seed.properties");

    private SeedDataLoaderTest() {}

    public static void main(String[] args) throws IOException {
        AccountRepository accounts = new InMemoryAccountRepository();
        RestaurantRepository restaurants = new InMemoryRestaurantRepository();
        CourierRepository couriers = new InMemoryCourierRepository();
        SeedDataLoader.load(CONFIG, accounts, restaurants, couriers);
        checkAccounts(accounts, restaurants);
        checkCouriers(couriers, accounts);
        checkRestaurants(restaurants);
        checkInvalidConfigurations();
        checkExistingRecords(accounts, restaurants);
        checkSharedDatabase();
        System.out.println("SeedDataLoaderTest passed");
    }

    private static void checkAccounts(AccountRepository accounts, RestaurantRepository restaurants) throws IOException {
        Properties properties = configuration();
        check(accounts.findAll().size() == 5, "five accounts are loaded");
        Set<Role> roles = EnumSet.noneOf(Role.class);
        for (int i = 1; i <= 5; i++) {
            String prefix = "account." + i + ".";
            Account account = accounts.findByEmail(properties.getProperty(prefix + "email"));
            check(account != null, "each configured account is accessible by email");
            check(account.role() == Role.valueOf(properties.getProperty(prefix + "role")),
                    "each account has its single configured role");
            check(account.firstName().equals(properties.getProperty(prefix + "firstName"))
                    && account.lastName().equals(properties.getProperty(prefix + "lastName")), "names load");
            roles.add(account.role());
            String password = properties.getProperty(prefix + "password");
            check(account.password().matches(password), "stored hash verifies the demo password");
            check(!account.password().matches("wrong-password"), "wrong password does not match");
            check(!account.password().hash().equals(password) && !account.password().salt().isBlank(),
                    "stored password is a salted hash");
            check(!account.toString().contains(password), "account output does not expose plaintext");
            if (account.role() == Role.RESTAURANT) {
                check(restaurants.findByName(account.restaurantName()) != null,
                        "restaurant account refers to a loaded restaurant");
            }
        }
        check(roles.equals(EnumSet.allOf(Role.class)), "all four roles are seeded");
    }

    private static void checkCouriers(CourierRepository couriers, AccountRepository accounts) throws IOException {
        Properties properties = configuration();
        check(couriers.findAll().size() == 2, "two courier profiles are loaded");
        for (int i = 1; i <= 2; i++) {
            String prefix = "courier." + i + ".";
            CourierProfile profile = couriers.findByAccountEmail(properties.getProperty(prefix + "accountEmail"));
            check(profile != null, "each configured courier profile is accessible");
            check(accounts.findByEmail(profile.accountEmail()).role() == Role.COURIER,
                    "each profile belongs to a courier account");
            check(profile.courierId().equals(profile.accountEmail()), "the account email is reused as the courier ID");
            check(profile.location().latitude() == Double.parseDouble(properties.getProperty(prefix + "latitude"))
                    && profile.location().longitude() == Double.parseDouble(properties.getProperty(prefix + "longitude")),
                    "courier location is preserved");
            check(profile.state() == CourierState.valueOf(properties.getProperty(prefix + "state")),
                    "courier state is preserved");
        }
    }

    private static void checkRestaurants(RestaurantRepository restaurants) {
        check(restaurants.findAll().size() == 3, "three restaurants are loaded");
        Restaurant boustan = restaurants.findByName("Boustan");
        Restaurant paused = restaurants.findByName("Paused Grill");
        Restaurant closed = restaurants.findByName("Closed Diner");
        check(boustan != null && boustan.status() == RestaurantStatus.OPEN, "Boustan stays open");
        check(paused != null && paused.status() == RestaurantStatus.PAUSED, "Paused Grill stays paused");
        check(closed != null && closed.status() == RestaurantStatus.CLOSED, "Closed Diner stays closed");
        check(boustan.items().size() == 3 && paused.items().size() == 1 && closed.items().size() == 1,
                "menus have no duplicate items");
        checkItem(boustan, "boustan-shawarma", "Shawarma", 1299, MenuItemStatus.AVAILABLE);
        checkItem(boustan, "boustan-fries", "Fries", 499, MenuItemStatus.AVAILABLE);
        checkItem(boustan, "boustan-beef-pita", "Oven-baked Beef Pita", 1499, MenuItemStatus.SOLD_OUT);
        checkItem(paused, "grill-burger", "Burger", 999, MenuItemStatus.AVAILABLE);
        checkItem(closed, "diner-pancakes", "Pancakes", 899, MenuItemStatus.AVAILABLE);
    }

    private static void checkItem(Restaurant restaurant, String id, String name, int price, MenuItemStatus status) {
        MenuItem item = restaurant.findItem(id);
        check(item != null && item.name().equals(name) && item.priceCents() == price && item.status() == status,
                "original menu item is preserved: " + id);
    }

    private static void checkInvalidConfigurations() throws IOException {
        reject("account.5.email", "customer@demo.example", "account.5.email");
        reject("account.5.email", " CUSTOMER@DEMO.EXAMPLE ", "account.5.email");
        reject("account.5.role", "ADMIN", "account.5.role");
        reject("account.5.role", "CUSTOMER,OPERATOR", "account.5.role");
        reject("account.5.role", "CUSTOMER", "accounts.count");
        reject("restaurant.3.status", "UNKNOWN", "restaurant.3.status");
        reject("restaurant.3.item.1.status", "UNKNOWN", "restaurant.3.item.1.status");
        reject("restaurant.3.item.1.priceCents", "-1", "priceCents");
        reject("restaurant.3.item.1.priceCents", "8.99", "priceCents");
        reject("restaurant.3.item.1.priceCents", "many", "priceCents");
        reject("restaurant.3.item.1.priceCents", "2147483648", "priceCents");
        reject("restaurant.3.name", "Boustan", "restaurant.3.name");
        reject("restaurant.1.item.3.id", "boustan-fries", "restaurant.1.item.3.id");
        reject("account.2.restaurantName", "Missing Cafe", "account.2.restaurantName");
        reject("account.5.email", "invalid-email", "account.5.email");
        reject("account.5.password", "short", "account.5.password");
        reject("courier.1.accountEmail", "customer@demo.example", "courier.1.accountEmail");
        reject("courier.1.latitude", "90.0001", "courier.1.location");
        reject("courier.1.latitude", "NaN", "courier.1.location");
        reject("courier.1.latitude", "north", "courier.1.location");
        reject("courier.1.longitude", "-180.0001", "courier.1.location");
        reject("courier.1.state", "UNKNOWN", "courier.1.state");
        reject("accounts.count", "many", "accounts.count");
        reject("restaurants.count", "-1", "restaurants.count");
        reject("restaurant.3.items.count", "0", "restaurant.3.items.count");
        for (String key : List.of("accounts.count", "restaurants.count", "couriers.count", "account.5.email", "account.5.role",
                "account.5.firstName", "account.5.lastName", "account.5.password", "account.2.restaurantName",
                "restaurant.3.name", "restaurant.3.status", "restaurant.3.items.count",
                "restaurant.3.item.1.id", "restaurant.3.item.1.name", "restaurant.3.item.1.priceCents",
                "restaurant.3.item.1.status", "courier.1.accountEmail", "courier.1.state")) {
            reject(key, null, key);
            reject(key, "   ", key);
        }
        reject("courier.1.latitude", null, "courier.1.location");
        reject("courier.1.longitude", null, "courier.1.location");
        reject("courier.1.latitude", "   ", "courier.1.location");
        reject("courier.1.longitude", "   ", "courier.1.location");

        // The parent exists, but this child path has never been created.
        Path directory = Files.createTempDirectory("githungry-missing-seed-");
        AccountRepository accounts = new InMemoryAccountRepository();
        RestaurantRepository restaurants = new InMemoryRestaurantRepository();
        try {
            try {
                SeedDataLoader.load(directory.resolve("missing.properties"), accounts, restaurants);
                throw new AssertionError("missing configuration must fail");
            } catch (IllegalStateException e) {
                check(e.getMessage().contains("missing.properties") && e.getMessage().contains("repository root"),
                        "missing file error explains path and working directory");
            }
            check(accounts.findAll().isEmpty() && restaurants.findAll().isEmpty(), "missing file writes nothing");
        } finally {
            Files.delete(directory);
        }
    }

    private static void reject(String key, String value, String errorKey) throws IOException {
        Properties properties = configuration();
        if (value == null) {
            properties.remove(key);
        } else {
            properties.setProperty(key, value);
        }
        Path file = Files.createTempFile("githungry-invalid-seed-", ".properties");
        AccountRepository accounts = new InMemoryAccountRepository();
        RestaurantRepository restaurants = new InMemoryRestaurantRepository();
        try {
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                properties.store(writer, "Invalid configuration for this test only");
            }
            try {
                SeedDataLoader.load(file, accounts, restaurants);
                throw new AssertionError("invalid property must fail: " + key);
            } catch (IllegalArgumentException e) {
                check(e.getMessage().contains(errorKey), "error identifies property: " + key);
                for (int i = 1; i <= 5; i++) {
                    String password = properties.getProperty("account." + i + ".password");
                    if (password != null && !password.isBlank()) {
                        check(!e.getMessage().contains(password), "errors do not expose passwords");
                    }
                }
            }
            check(accounts.findAll().isEmpty() && restaurants.findAll().isEmpty(),
                    "invalid configuration leaves both repositories empty: " + key);
        } finally {
            Files.delete(file);
        }
    }

    private static void checkExistingRecords(AccountRepository accounts, RestaurantRepository restaurants) {
        List<Account> originalAccounts = accounts.findAll();
        List<Restaurant> originalRestaurants = restaurants.findAll();
        RestaurantRepository emptyRestaurants = new InMemoryRestaurantRepository();
        try {
            SeedDataLoader.load(CONFIG, accounts, emptyRestaurants);
            throw new AssertionError("existing email must fail");
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains("email"), "existing email is reported");
            check(emptyRestaurants.findAll().isEmpty(), "existing account conflict inserts no restaurants");
        }
        AccountRepository emptyAccounts = new InMemoryAccountRepository();
        try {
            SeedDataLoader.load(CONFIG, emptyAccounts, restaurants);
            throw new AssertionError("existing restaurant must fail");
        } catch (IllegalArgumentException e) {
            check(emptyAccounts.findAll().isEmpty(), "existing restaurant conflict inserts no accounts");
        }
        check(accounts.findAll().equals(originalAccounts) && restaurants.findAll().equals(originalRestaurants),
                "preexisting records are preserved");
    }

    private static void checkSharedDatabase() {
        Database database = Database.getInstance();
        List<Account> accounts = database.accounts().findAll();
        List<Restaurant> restaurants = database.restaurants().findAll();
        check(accounts.size() == 5 && restaurants.size() == 3, "database uses the configuration");
        check(database.couriers().findAll().size() == 2, "database stores seeded courier profiles");
        for (int i = 0; i < 3; i++) {
            check(Database.getInstance() == database, "database singleton is unchanged");
            check(database.accounts().findAll().equals(accounts) && database.restaurants().findAll().equals(restaurants),
                    "repeated access does not duplicate data");
            check(database.accounts().findByEmail(accounts.get(0).email()) == accounts.get(0),
                    "repeated access does not recreate accounts or rehash passwords");
            check(database.restaurants().findByName(restaurants.get(0).name()) == restaurants.get(0),
                    "repeated access does not recreate restaurants");
        }
        for (Restaurant restaurant : restaurants) {
            check(database.orders().findByRestaurant(restaurant.name()).isEmpty(), "seeding does not create orders");
        }
    }

    private static Properties configuration() throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(CONFIG, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
