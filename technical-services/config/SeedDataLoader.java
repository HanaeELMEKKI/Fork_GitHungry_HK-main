package technicalservices.config;

import domain.delivery.CourierProfile;
import domain.delivery.CourierState;
import domain.reg.Account;
import domain.reg.AccountValidator;
import domain.reg.FieldError;
import domain.reg.Registration;
import domain.reg.Role;
import domain.common.Location;
import domain.restaurant.MenuItem;
import domain.restaurant.MenuItemStatus;
import domain.restaurant.Restaurant;
import domain.restaurant.RestaurantStatus;
import technicalservices.persistence.AccountRepository;
import technicalservices.persistence.CourierRepository;
import technicalservices.persistence.InMemoryCourierRepository;
import technicalservices.persistence.RestaurantRepository;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.Properties;
import java.util.Set;

// Reads trusted demo data before the shared database is used.
public final class SeedDataLoader {

    private SeedDataLoader() {}

    // Kept for existing callers that seed only REG and restaurant data.
    public static void load(Path path, AccountRepository accounts, RestaurantRepository restaurants) {
        load(path, accounts, restaurants, new InMemoryCourierRepository());
    }

    // Existing callers may ignore the returned customer-location configuration.
    public static CustomerLocations load(Path path, AccountRepository accounts, RestaurantRepository restaurants,
                                         CourierRepository couriers) {
        SeedData seed = readSeed(path, accounts, restaurants, couriers);
        storeSeed(seed, accounts, restaurants, couriers);
        return seed.customerLocations();
    }

    // Preparation may read repositories for conflicts, but all validation and hashing precede writes.
    private static SeedData readSeed(Path path, AccountRepository accounts, RestaurantRepository restaurants,
                                     CourierRepository couriers) {
        Properties properties = readProperties(path);
        List<Restaurant> parsedRestaurants = parseRestaurants(properties, restaurants);
        List<Registration> parsedAccounts = parseAccounts(properties, accounts, parsedRestaurants);
        CustomerLocations locations = parseCustomerLocations(properties, parsedAccounts);
        List<CourierProfile> parsedCouriers = parseCouriers(properties, couriers, parsedAccounts);
        return new SeedData(parsedRestaurants, prepareAccounts(parsedAccounts), locations, parsedCouriers);
    }

    private static Properties readProperties(Path path) {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            // Do not include configuration values (especially passwords) in errors.
            throw new IllegalStateException("Cannot read seed configuration at " + path
                    + ". Check the file and run from the repository root.");
        }
        return properties;
    }

    private static List<Restaurant> parseRestaurants(Properties properties, RestaurantRepository restaurants) {
        List<Restaurant> parsedRestaurants = new ArrayList<>();
        Set<String> restaurantNames = new HashSet<>();
        int restaurantCount = number(properties, "restaurants.count", 1);
        for (int i = 1; i <= restaurantCount; i++) {
            String prefix = "restaurant." + i + ".";
            String name = required(properties, prefix + "name");
            if (!restaurantNames.add(name) || restaurants.findByName(name) != null) {
                throw invalid(prefix + "name", "duplicate restaurant name");
            }
            RestaurantStatus status = enumValue(properties, prefix + "status", RestaurantStatus.class);
            List<MenuItem> items = parseMenuItems(properties, prefix);
            parsedRestaurants.add(new Restaurant(name, status, items, requiredLocation(properties, prefix)));
        }
        return parsedRestaurants;
    }

    private static List<MenuItem> parseMenuItems(Properties properties, String prefix) {
        List<MenuItem> items = new ArrayList<>();
        Set<String> itemIds = new HashSet<>();
        int itemCount = number(properties, prefix + "items.count", 1);
        for (int j = 1; j <= itemCount; j++) {
            String itemPrefix = prefix + "item." + j + ".";
            String id = required(properties, itemPrefix + "id");
            if (!itemIds.add(id)) {
                throw invalid(itemPrefix + "id", "duplicate menu item ID within restaurant");
            }
            items.add(new MenuItem(id, required(properties, itemPrefix + "name"),
                    number(properties, itemPrefix + "priceCents", 0),
                    enumValue(properties, itemPrefix + "status", MenuItemStatus.class)));
        }
        return items;
    }

    private static List<Registration> parseAccounts(Properties properties, AccountRepository accounts,
                                                     List<Restaurant> parsedRestaurants) {
        Set<String> restaurantNames = new HashSet<>();
        for (Restaurant restaurant : parsedRestaurants) {
            restaurantNames.add(restaurant.name());
        }
        List<Registration> parsedAccounts = new ArrayList<>();
        Set<String> emails = new HashSet<>();
        Set<Role> roles = EnumSet.noneOf(Role.class);
        int accountCount = number(properties, "accounts.count", 1);
        for (int i = 1; i <= accountCount; i++) {
            String prefix = "account." + i + ".";
            Role role = enumValue(properties, prefix + "role", Role.class);
            String restaurantName = role == Role.RESTAURANT
                    ? required(properties, prefix + "restaurantName")
                    : properties.getProperty(prefix + "restaurantName", "").strip();
            String password = requiredPassword(properties, prefix + "password");
            Registration registration = new Registration(role, restaurantName,
                    required(properties, prefix + "firstName"), required(properties, prefix + "lastName"),
                    required(properties, prefix + "email"), password, password);
            List<FieldError> errors = AccountValidator.validateRegistration(registration);
            if (!errors.isEmpty()) {
                throw invalid(prefix + errors.get(0).field(), errors.get(0).message());
            }
            if (!emails.add(registration.email()) || accounts.findByEmail(registration.email()) != null) {
                throw invalid(prefix + "email", "duplicate account email");
            }
            if (role == Role.RESTAURANT && !restaurantNames.contains(restaurantName)) {
                throw invalid(prefix + "restaurantName", "must reference a seeded restaurant");
            }
            parsedAccounts.add(registration);
            roles.add(role);
        }
        if (!roles.containsAll(EnumSet.allOf(Role.class))) {
            throw invalid("accounts.count", "at least one account for each role is required");
        }
        return parsedAccounts;
    }

    private static CustomerLocations parseCustomerLocations(Properties properties, List<Registration> parsedAccounts) {
        Map<String, Location> customerLocations = new HashMap<>();
        Set<String> accountPrefixes = new HashSet<>();
        for (int i = 1; i <= parsedAccounts.size(); i++) {
            String prefix = "account." + i + ".";
            accountPrefixes.add(prefix);
            Registration account = parsedAccounts.get(i - 1);
            if (account.role() == Role.CUSTOMER) {
                customerLocations.put(account.email(), requiredLocation(properties, prefix));
            } else if (properties.containsKey(prefix + "latitude") || properties.containsKey(prefix + "longitude")) {
                throw invalid(prefix + "location", "account coordinates require a seeded CUSTOMER account");
            }
        }
        for (String key : properties.stringPropertyNames()) {
            if (key.startsWith("account.") && (key.endsWith(".latitude") || key.endsWith(".longitude"))
                    && !accountPrefixes.contains(key.substring(0, key.lastIndexOf('.') + 1))) {
                throw invalid(key, "must reference a seeded CUSTOMER account");
            }
        }
        return new CustomerLocations(customerLocations);
    }

    private static List<CourierProfile> parseCouriers(Properties properties, CourierRepository couriers,
                                                      List<Registration> parsedAccounts) {
        Map<String, Role> rolesByEmail = new HashMap<>();
        for (Registration account : parsedAccounts) {
            rolesByEmail.put(account.email(), account.role());
        }
        List<CourierProfile> parsedCouriers = new ArrayList<>();
        Set<String> courierEmails = new HashSet<>();
        int courierCount = number(properties, "couriers.count", 1);
        for (int i = 1; i <= courierCount; i++) {
            String prefix = "courier." + i + ".";
            String accountEmail = required(properties, prefix + "accountEmail").toLowerCase(Locale.ROOT);
            if (!courierEmails.add(accountEmail)) {
                throw invalid(prefix + "accountEmail", "duplicate courier account email");
            }
            if (rolesByEmail.get(accountEmail) != Role.COURIER) {
                throw invalid(prefix + "accountEmail", "must reference a seeded courier account");
            }
            if (couriers.findByAccountEmail(accountEmail) != null) {
                throw invalid(prefix + "accountEmail", "courier profile already exists");
            }
            Location courierLocation = requiredLocation(properties, prefix);
            parsedCouriers.add(new CourierProfile(accountEmail, courierLocation,
                    enumValue(properties, prefix + "state", CourierState.class)));
        }
        return parsedCouriers;
    }

    // Account.from uses PasswordHash.of; plaintext never enters stored Accounts.
    private static List<Account> prepareAccounts(List<Registration> parsedAccounts) {
        List<Account> storedAccounts = new ArrayList<>();
        for (Registration registration : parsedAccounts) {
            storedAccounts.add(Account.from(registration));
        }
        return storedAccounts;
    }

    // Preserve insertion order and partial writes when a repository refuses an insertion.
    private static void storeSeed(SeedData seed, AccountRepository accounts, RestaurantRepository restaurants,
                                   CourierRepository couriers) {
        for (Restaurant restaurant : seed.restaurants()) {
            if (!restaurants.add(restaurant)) {
                throw invalid("restaurants", "restaurant already exists");
            }
        }
        for (Account account : seed.accounts()) {
            if (!accounts.add(account)) {
                throw invalid("accounts", "account already exists");
            }
        }
        for (CourierProfile courier : seed.couriers()) {
            if (!couriers.add(courier)) {
                throw invalid("couriers", "courier profile already exists");
            }
        }
    }

    private record SeedData(List<Restaurant> restaurants, List<Account> accounts,
                            CustomerLocations customerLocations, List<CourierProfile> couriers) {}

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw invalid(key, "required property is missing or blank");
        }
        return value.strip();
    }

    private static String requiredPassword(Properties properties, String key) {
        required(properties, key);
        return properties.getProperty(key); // Preserve intentional password spaces.
    }

    private static int number(Properties properties, String key, int minimum) {
        String value = required(properties, key);
        try {
            int number = Integer.parseInt(value);
            if (number >= minimum) {
                return number;
            }
        } catch (NumberFormatException e) {
            // Use the same clear error for malformed and overflowing numbers.
        }
        throw invalid(key, "must be an integer of at least " + minimum);
    }

    private static Location requiredLocation(Properties properties, String prefix) {
        String latitude = properties.getProperty(prefix + "latitude");
        String longitude = properties.getProperty(prefix + "longitude");
        if (latitude == null || longitude == null) throw invalid(prefix + "location", "latitude and longitude must both be provided");
        try {
            return new Location(Double.parseDouble(latitude), Double.parseDouble(longitude));
        } catch (IllegalArgumentException e) {
            throw invalid(prefix + "location", "coordinates must be valid latitude and longitude");
        }
    }

    private static <E extends Enum<E>> E enumValue(Properties properties, String key, Class<E> type) {
        String value = required(properties, key);
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            throw invalid(key, "expected one of " + List.of(type.getEnumConstants()));
        }
    }

    private static IllegalArgumentException invalid(String key, String reason) {
        return new IllegalArgumentException("Invalid seed property '" + key + "': " + reason + ".");
    }
}
