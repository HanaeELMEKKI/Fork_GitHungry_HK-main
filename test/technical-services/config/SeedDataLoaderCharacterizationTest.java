package technicalservices.config;

import domain.common.Location;
import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.reg.Account;
import domain.reg.Registration;
import domain.reg.Role;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import technicalservices.persistence.*;

import java.io.StringReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

// R3 baseline: exercise only the public loaders and repository interfaces, before any refactoring.
class SeedDataLoaderCharacterizationTest {
    @TempDir Path directory;
    private final AccountStore accounts = new AccountStore();
    private final RestaurantStore restaurants = new RestaurantStore();
    private final CourierStore couriers = new CourierStore();
    private final List<String> insertions = new ArrayList<>();

    @Test
    void loadsFieldsNormalizesEmailsAndPreservesPasswordSpaces() throws Exception {
        Properties p = configuration();
        p.setProperty("account.1.email", " CUSTOMER@EXAMPLE.COM ");
        p.setProperty("account.1.firstName", " Alex ");
        p.setProperty("account.1.password", "  secret-pass  ");
        p.setProperty("courier.1.accountEmail", " COURIER@EXAMPLE.COM ");
        CustomerLocations locations = load(p);

        assertEquals(List.of("Cafe", "Diner"), restaurants.findAll().stream().map(Restaurant::name).toList());
        Restaurant cafe = restaurants.findByName("Cafe");
        assertEquals(RestaurantStatus.OPEN, cafe.status());
        assertEquals(new Location(90, -180), cafe.location());
        assertEquals(List.of(new MenuItem("meal", "Soup", 0, MenuItemStatus.SOLD_OUT)), cafe.items());
        assertEquals(new Restaurant("Diner", RestaurantStatus.CLOSED,
                List.of(new MenuItem("meal", "Soup", 725, MenuItemStatus.AVAILABLE)), new Location(0, 0)),
                restaurants.findByName("Diner"));
        assertEquals(4, accounts.findAll().size());
        List<Role> roles = List.of(Role.CUSTOMER, Role.RESTAURANT, Role.COURIER, Role.OPERATOR);
        for (int i = 0; i < roles.size(); i++) {
            Account account = accounts.findAll().get(i);
            assertEquals(roles.get(i), account.role());
            assertEquals(List.of("customer", "restaurant", "courier", "operator").get(i) + "@example.com", account.email());
            assertEquals("Alex", account.firstName());
            assertEquals("Demo", account.lastName());
            assertEquals(i == 1 ? "Cafe" : "", account.restaurantName());
            String password = i == 0 ? "  secret-pass  " : "secret-pass";
            assertTrue(account.password().matches(password));
            assertFalse(account.password().matches("wrong-password"));
            assertNotEquals(password, account.password().hash());
            assertFalse(account.password().salt().isBlank());
            assertFalse(account.toString().contains(password));
        }
        assertFalse(accounts.findByEmail("customer@example.com").password().matches("secret-pass"));
        assertEquals(Map.of("customer@example.com", new Location(-90, 180)), locations.byEmail());
        assertEquals(new Location(-90, 180), locations.findByEmail(" CUSTOMER@EXAMPLE.COM "));
        assertNull(locations.findByEmail("courier@example.com"));
        assertNull(locations.findByEmail(null));
        assertThrows(UnsupportedOperationException.class, () -> locations.byEmail().clear());
        assertEquals(List.of(new CourierProfile("courier@example.com", new Location(45.5, -73.5), CourierState.OFFLINE)),
                couriers.findAll());
    }

    @Test
    void legacyOverloadLoadsAccountsAndRestaurantsAndStillValidatesCouriers() throws Exception {
        SeedDataLoader.load(write(configuration()), accounts, restaurants);
        assertEquals(4, accounts.findAll().size());
        assertEquals(2, restaurants.findAll().size());
        assertTrue(accounts.findByEmail("restaurant@example.com").password().matches("secret-pass"));
        Properties invalid = configuration();
        invalid.setProperty("courier.1.state", "unknown");
        AccountRepository emptyAccounts = new InMemoryAccountRepository();
        RestaurantRepository emptyRestaurants = new InMemoryRestaurantRepository();
        Path file = write(invalid);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> SeedDataLoader.load(file, emptyAccounts, emptyRestaurants));
        assertEquals(message("courier.1.state", "expected one of [OFFLINE, IDLE, ASSIGNED, CARRYING]"), error.getMessage());
        assertTrue(emptyAccounts.findAll().isEmpty());
        assertTrue(emptyRestaurants.findAll().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "restaurants.count, 0, must be an integer of at least 1",
            "restaurant.1.status, open, 'expected one of [OPEN, PAUSED, CLOSED]'",
            "restaurant.1.item.1.priceCents, -1, must be an integer of at least 0",
            "restaurant.1.item.1.priceCents, 2147483648, must be an integer of at least 0",
            "restaurant.1.item.1.status, unknown, 'expected one of [AVAILABLE, SOLD_OUT]'",
            "restaurant.2.name, Cafe, duplicate restaurant name",
            "account.4.email, ' CUSTOMER@EXAMPLE.COM ', duplicate account email",
            "account.4.email, invalid, Enter a valid email address.",
            "account.4.password, short, Password must be at least 8 characters.",
            "account.4.role, customer, 'expected one of [CUSTOMER, RESTAURANT, COURIER, OPERATOR]'",
            "account.4.role, CUSTOMER, at least one account for each role is required",
            "account.2.restaurantName, Missing, must reference a seeded restaurant",
            "account.1.restaurantName, Cafe, Restaurant name is only for restaurant accounts.",
            "courier.1.accountEmail, missing@example.com, must reference a seeded courier account",
            "courier.1.accountEmail, customer@example.com, must reference a seeded courier account",
            "courier.1.state, unknown, 'expected one of [OFFLINE, IDLE, ASSIGNED, CARRYING]'"
    })
    void rejectsRepresentativeInvalidValuesWithoutWriting(String key, String value, String reason) throws Exception {
        Properties p = configuration();
        p.setProperty(key, value);
        String errorKey = key.equals("account.4.role") && value.equals("CUSTOMER") ? "accounts.count"
                : key.equals("account.1.restaurantName") ? "account.1.restaurant-name" : key;
        reject(p, errorKey, reason);
        assertEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"restaurants.count", "restaurant.1.name", "restaurant.1.item.1.id",
            "account.1.role", "account.1.password", "courier.1.state"})
    void rejectsMissingRequiredProperties(String key) throws Exception {
        Properties p = configuration();
        p.remove(key);
        reject(p, key, "required property is missing or blank");
        assertEmpty();
    }

    @Test
    void rejectsDuplicateMenuIdsBeforeReadingTheDuplicateItemFields() throws Exception {
        Properties p = configuration();
        p.setProperty("restaurant.1.items.count", "2");
        p.setProperty("restaurant.1.item.2.id", "meal");
        reject(p, "restaurant.1.item.2.id", "duplicate menu item ID within restaurant");
        assertEmpty();
    }

    @Test
    void acceptsDuplicateMenuNamesAndCaseDistinctRestaurantNames() throws Exception {
        Properties p = configuration();
        p.setProperty("restaurant.2.name", "cafe");
        p.setProperty("restaurant.1.items.count", "2");
        p.setProperty("restaurant.1.item.2.id", "second");
        p.setProperty("restaurant.1.item.2.name", "Soup");
        p.setProperty("restaurant.1.item.2.priceCents", "25");
        p.setProperty("restaurant.1.item.2.status", "AVAILABLE");
        load(p);
        assertNotNull(restaurants.findByName("cafe"));
        assertEquals(List.of("Soup", "Soup"), restaurants.findByName("Cafe").items().stream().map(MenuItem::name).toList());
    }

    @ParameterizedTest
    @CsvSource({
            "restaurant.1.latitude, NaN, restaurant.1.location, coordinates must be valid latitude and longitude",
            "account.1.latitude, north, account.1.location, coordinates must be valid latitude and longitude",
            "account.1.longitude, 180.01, account.1.location, coordinates must be valid latitude and longitude",
            "account.1.latitude, , account.1.location, latitude and longitude must both be provided",
            "account.2.latitude, 0, account.2.location, account coordinates require a seeded CUSTOMER account",
            "account.9.latitude, 0, account.9.latitude, must reference a seeded CUSTOMER account",
            "courier.1.latitude, Infinity, courier.1.location, coordinates must be valid latitude and longitude",
            "courier.1.longitude, , courier.1.location, latitude and longitude must both be provided"
    })
    void rejectsInvalidLocationsWithoutChangingExistingEntries(String key, String value, String errorKey, String reason) throws Exception {
        Account existingAccount = Account.from(new Registration(Role.OPERATOR, "", "Old", "User",
                "old@example.com", "old-password", "old-password"));
        Restaurant existingRestaurant = new Restaurant("Old", RestaurantStatus.PAUSED, List.of());
        CourierProfile existingCourier = new CourierProfile("old@example.com", new Location(0, 0), CourierState.IDLE);
        accounts.delegate.add(existingAccount);
        restaurants.delegate.add(existingRestaurant);
        couriers.delegate.add(existingCourier);
        Properties p = configuration();
        if (value == null) p.remove(key); else p.setProperty(key, value);
        reject(p, errorKey, reason);
        assertTrue(insertions.isEmpty());
        assertEquals(List.of(existingAccount), accounts.findAll());
        assertEquals(List.of(existingRestaurant), restaurants.findAll());
        assertEquals(List.of(existingCourier), couriers.findAll());
        assertSame(existingAccount, accounts.findByEmail("old@example.com"));
        assertSame(existingRestaurant, restaurants.findByName("Old"));
        assertSame(existingCourier, couriers.findByAccountEmail("old@example.com"));
    }

    @Test
    void duplicatePropertiesUseLastValueForCustomerCoordinates() throws Exception {
        Path file = write(configuration());
        Files.writeString(file, "\naccount.1.latitude=12.5\n", StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
        CustomerLocations locations = SeedDataLoader.load(file, accounts, restaurants, couriers);
        assertEquals(new Location(12.5, 180), locations.findByEmail("customer@example.com"));
    }

    @Test
    void rejectsNormalizedDuplicateCourierBeforeItsMissingCoordinates() throws Exception {
        Properties p = configuration();
        p.setProperty("couriers.count", "2");
        p.setProperty("courier.2.accountEmail", " COURIER@EXAMPLE.COM ");
        reject(p, "courier.2.accountEmail", "duplicate courier account email");
        assertEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ASSIGNED", "CARRYING"})
    void assignmentStatesExposeDomainErrorBecauseSeedHasNoAssignment(String state) throws Exception {
        Properties p = configuration();
        p.setProperty("courier.1.state", state);
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> load(p));
        assertEquals("Assigned and carrying couriers require an assignment, and idle couriers cannot have one.", error.getMessage());
        assertEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"restaurant", "account", "courier"})
    void existingRepositoryConflictsWriteNothing(String section) throws Exception {
        load(configuration());
        List<Account> originalAccounts = accounts.findAll();
        List<Restaurant> originalRestaurants = restaurants.findAll();
        List<CourierProfile> originalCouriers = couriers.findAll();
        if (!section.equals("restaurant")) restaurants.clear();
        if (!section.equals("account")) accounts.clear();
        if (!section.equals("courier")) couriers.clear();
        insertions.clear();
        String key = switch (section) {
            case "restaurant" -> "restaurant.1.name";
            case "account" -> "account.1.email";
            default -> "courier.1.accountEmail";
        };
        String reason = switch (section) {
            case "restaurant" -> "duplicate restaurant name";
            case "account" -> "duplicate account email";
            default -> "courier profile already exists";
        };
        reject(configuration(), key, reason);
        assertTrue(insertions.isEmpty());
        assertEquals(section.equals("account") ? originalAccounts : List.of(), accounts.findAll());
        assertEquals(section.equals("restaurant") ? originalRestaurants : List.of(), restaurants.findAll());
        assertEquals(section.equals("courier") ? originalCouriers : List.of(), couriers.findAll());
    }

    @Test
    void repositoryAccountsCannotSupplyMissingSeedRolesOrReferences() throws Exception {
        accounts.delegate.add(Account.from(new Registration(Role.OPERATOR, "", "Old", "User",
                "old@example.com", "old-password", "old-password")));
        Properties missingRole = configuration();
        missingRole.setProperty("accounts.count", "3");
        reject(missingRole, "accounts.count", "at least one account for each role is required");
        accounts.delegate.add(Account.from(new Registration(Role.COURIER, "", "Old", "User",
                "external@example.com", "old-password", "old-password")));
        Properties externalCourier = configuration();
        externalCourier.setProperty("courier.1.accountEmail", "external@example.com");
        reject(externalCourier, "courier.1.accountEmail", "must reference a seeded courier account");
        restaurants.delegate.add(new Restaurant("External", RestaurantStatus.OPEN, List.of()));
        Properties externalRestaurant = configuration();
        externalRestaurant.setProperty("account.2.restaurantName", "External");
        reject(externalRestaurant, "account.2.restaurantName", "must reference a seeded restaurant");
        assertTrue(insertions.isEmpty());
        assertEquals(2, accounts.findAll().size());
        assertEquals(1, restaurants.findAll().size());
        assertTrue(couriers.findAll().isEmpty());
    }

    @Test
    void sectionValidationRunsRestaurantsThenAccountsThenCustomersThenCouriers() throws Exception {
        Properties p = configuration();
        p.setProperty("restaurant.2.item.1.priceCents", "bad");
        p.setProperty("account.1.email", "bad");
        p.remove("account.1.latitude");
        p.setProperty("courier.1.state", "bad");
        reject(p, "restaurant.2.item.1.priceCents", "must be an integer of at least 0");
        p.setProperty("restaurant.2.item.1.priceCents", "725");
        reject(p, "account.1.email", "Enter a valid email address.");
        p.setProperty("account.1.email", "customer@example.com");
        reject(p, "account.1.location", "latitude and longitude must both be provided");
        p.setProperty("account.1.latitude", "-90");
        reject(p, "courier.1.state", "expected one of [OFFLINE, IDLE, ASSIGNED, CARRYING]");
        assertEmpty();
    }

    @Test
    void requiredPasswordPrecedesNameValidationAndCourierCoordinatesPrecedeState() throws Exception {
        Properties p = configuration();
        p.setProperty("account.1.firstName", "123");
        p.remove("account.1.password");
        reject(p, "account.1.password", "required property is missing or blank");
        p.setProperty("account.1.password", "secret-pass");
        p.setProperty("account.1.email", "bad");
        reject(p, "account.1.first-name", "First name can only contain letters, spaces, apostrophes, hyphens, and periods.");
        p = configuration();
        p.remove("courier.1.latitude");
        p.setProperty("courier.1.state", "bad");
        reject(p, "courier.1.location", "latitude and longitude must both be provided");
        assertEmpty();
    }

    @Test
    void insertsAllRestaurantsThenAccountsThenCouriersInConfigurationOrder() throws Exception {
        load(configuration());
        assertEquals(List.of("restaurant:Cafe", "restaurant:Diner", "account:customer@example.com",
                "account:restaurant@example.com", "account:courier@example.com", "account:operator@example.com",
                "courier:courier@example.com"), insertions);
    }

    @ParameterizedTest
    @CsvSource({"restaurant, 1, 0, 0", "account, 2, 1, 0", "courier, 2, 5, 1"})
    void failedInsertionLeavesEarlierWritesAndStopsPersistence(String section, int restaurantCount, int accountCount, int courierCount) throws Exception {
        // Fail the second insertion in each section, including a second distinct seeded courier.
        Properties p = configuration();
        p.setProperty("accounts.count", "5");
        for (String field : List.of("role", "firstName", "lastName", "password")) {
            p.setProperty("account.5." + field, p.getProperty("account.3." + field));
        }
        p.setProperty("account.5.email", "second@example.com");
        p.setProperty("couriers.count", "2");
        for (String field : List.of("latitude", "longitude", "state")) {
            p.setProperty("courier.2." + field, p.getProperty("courier.1." + field));
        }
        p.setProperty("courier.2.accountEmail", "second@example.com");
        if (section.equals("restaurant")) restaurants.failAt = 2;
        if (section.equals("account")) accounts.failAt = 2;
        if (section.equals("courier")) couriers.failAt = 2;
        reject(p, section.equals("restaurant") ? "restaurants" : section.equals("account") ? "accounts" : "couriers",
                section.equals("restaurant") ? "restaurant already exists"
                        : section.equals("account") ? "account already exists" : "courier profile already exists");
        assertEquals(restaurantCount, restaurants.findAll().size());
        assertEquals(accountCount, accounts.findAll().size());
        assertEquals(courierCount, couriers.findAll().size());
        assertEquals(restaurantCount + accountCount + courierCount + 1, insertions.size());
        assertEquals(section + ":" + (section.equals("restaurant") ? "Diner"
                : section.equals("account") ? "restaurant@example.com" : "second@example.com"), insertions.getLast());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "malformed-unicode"})
    void fileReadingFailuresHideConfigurationValuesAndWriteNothing(String kind) throws Exception {
        Path file = directory.resolve("seed.properties");
        if (kind.equals("malformed-unicode")) Files.writeString(file, "password=secret-pass\nbad=\\uZZZZ\n");
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> SeedDataLoader.load(file, accounts, restaurants, couriers));
        assertEquals("Cannot read seed configuration at " + file + ". Check the file and run from the repository root.", error.getMessage());
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains("secret-pass"));
        assertEmpty();
    }

    private CustomerLocations load(Properties p) throws Exception {
        return SeedDataLoader.load(write(p), accounts, restaurants, couriers);
    }

    private Path write(Properties p) throws Exception {
        Path file = directory.resolve("seed.properties");
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            p.store(writer, "R3 temporary fixture");
        }
        return file;
    }

    private void reject(Properties p, String key, String reason) {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> load(p));
        assertEquals(message(key, reason), error.getMessage());
        assertFalse(error.getMessage().contains("secret-pass"));
    }

    private static String message(String key, String reason) {
        return "Invalid seed property '" + key + "': " + reason + ".";
    }

    private void assertEmpty() {
        assertTrue(insertions.isEmpty());
        assertTrue(accounts.findAll().isEmpty());
        assertTrue(restaurants.findAll().isEmpty());
        assertTrue(couriers.findAll().isEmpty());
    }

    // Independent of the real demo file, so future demo edits do not silently rewrite this baseline.
    private static Properties configuration() throws Exception {
        Properties p = new Properties();
        p.load(new StringReader("""
                restaurants.count=2
                restaurant.1.name=Cafe
                restaurant.1.status=OPEN
                restaurant.1.latitude=90
                restaurant.1.longitude=-180
                restaurant.1.items.count=1
                restaurant.1.item.1.id=meal
                restaurant.1.item.1.name=Soup
                restaurant.1.item.1.priceCents=0
                restaurant.1.item.1.status=SOLD_OUT
                restaurant.2.name=Diner
                restaurant.2.status=CLOSED
                restaurant.2.latitude=0
                restaurant.2.longitude=0
                restaurant.2.items.count=1
                restaurant.2.item.1.id=meal
                restaurant.2.item.1.name=Soup
                restaurant.2.item.1.priceCents=725
                restaurant.2.item.1.status=AVAILABLE
                accounts.count=4
                account.1.latitude=-90
                account.1.longitude=180
                account.2.restaurantName=Cafe
                couriers.count=1
                courier.1.accountEmail=courier@example.com
                courier.1.latitude=45.5
                courier.1.longitude=-73.5
                courier.1.state=OFFLINE
                """));
        List<String> roles = List.of("CUSTOMER", "RESTAURANT", "COURIER", "OPERATOR");
        List<String> emails = List.of("customer", "restaurant", "courier", "operator");
        for (int i = 1; i <= 4; i++) {
            String prefix = "account." + i + ".";
            p.setProperty(prefix + "role", roles.get(i - 1));
            p.setProperty(prefix + "email", emails.get(i - 1) + "@example.com");
            p.setProperty(prefix + "firstName", "Alex");
            p.setProperty(prefix + "lastName", "Demo");
            p.setProperty(prefix + "password", "secret-pass");
        }
        return p;
    }

    // Delegation keeps real repository semantics; only add() records calls and can refuse an insertion.
    private final class AccountStore implements AccountRepository {
        final AccountRepository delegate = new InMemoryAccountRepository();
        int failAt = -1;
        int attempts;
        public boolean add(Account account) {
            insertions.add("account:" + account.email());
            return ++attempts != failAt && delegate.add(account);
        }
        public Account findByEmail(String email) { return delegate.findByEmail(email); }
        public List<Account> findAll() { return delegate.findAll(); }
        public void clear() { delegate.clear(); }
    }

    private final class RestaurantStore implements RestaurantRepository {
        final RestaurantRepository delegate = new InMemoryRestaurantRepository();
        int failAt = -1;
        int attempts;
        public boolean add(Restaurant restaurant) {
            insertions.add("restaurant:" + restaurant.name());
            return ++attempts != failAt && delegate.add(restaurant);
        }
        public Restaurant findByName(String name) { return delegate.findByName(name); }
        public boolean replace(Restaurant expected, Restaurant replacement) { return delegate.replace(expected, replacement); }
        public List<Restaurant> findAll() { return delegate.findAll(); }
        public void clear() { delegate.clear(); }
    }

    private final class CourierStore implements CourierRepository {
        final CourierRepository delegate = new InMemoryCourierRepository();
        int failAt = -1;
        int attempts;
        public boolean add(CourierProfile courier) {
            insertions.add("courier:" + courier.accountEmail());
            return ++attempts != failAt && delegate.add(courier);
        }
        public CourierProfile findByAccountEmail(String email) { return delegate.findByAccountEmail(email); }
        public boolean replace(CourierProfile expected, CourierProfile replacement) { return delegate.replace(expected, replacement); }
        public List<CourierProfile> findAll() { return delegate.findAll(); }
        public List<CourierProfile> findIdle() { return delegate.findIdle(); }
        public void clear() { delegate.clear(); }
    }
}
