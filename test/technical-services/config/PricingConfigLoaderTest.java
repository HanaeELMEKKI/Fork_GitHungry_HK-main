package technicalservices.config;

import domain.pricing.PricingConfig;
import technicalservices.persistence.Database;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

// Checks that pricing values come from pricing.properties and that bad values are refused.
// Run from the repository root: python test/run_tests.py
public final class PricingConfigLoaderTest {

    private static final Path CONFIG = Path.of("technical-services/config/pricing.properties");
    private static final List<String> KEYS = List.of("pricing.deliveryFeeCents", "pricing.serviceFeeCents",
            "pricing.smallOrderThresholdCents", "pricing.smallOrderSurchargeCents");

    private PricingConfigLoaderTest() {}

    public static void main(String[] args) throws IOException {
        checkConfiguredValues();
        checkInvalidValues();
        checkMissingFile();
        checkSharedDatabase();
        System.out.println("PricingConfigLoaderTest passed");
    }

    private static void checkConfiguredValues() throws IOException {
        Properties properties = configuration();
        PricingConfig pricing = PricingConfigLoader.load(CONFIG);
        check(pricing.deliveryFeeCents() == number(properties, KEYS.get(0)), "delivery fee comes from the file");
        check(pricing.serviceFeeCents() == number(properties, KEYS.get(1)), "service fee comes from the file");
        check(pricing.smallOrderThresholdCents() == number(properties, KEYS.get(2)), "threshold comes from the file");
        check(pricing.smallOrderSurchargeCents() == number(properties, KEYS.get(3)), "surcharge comes from the file");

        Properties changed = configuration();
        changed.setProperty("pricing.deliveryFeeCents", "450");
        changed.setProperty("pricing.smallOrderSurchargeCents", " 0 ");
        PricingConfig edited = loadFrom(changed);
        check(edited.deliveryFeeCents() == 450, "editing the file changes the fee without touching code");
        check(edited.smallOrderSurchargeCents() == 0, "a zero surcharge is allowed and spaces are ignored");
    }

    private static void checkInvalidValues() throws IOException {
        for (String key : KEYS) {
            reject(key, null);
            reject(key, "   ");
            reject(key, "-1");
            reject(key, "3.99");
            reject(key, "free");
            reject(key, "99999999999");
        }
        try {
            new PricingConfig(399, -200, 1500, 250);
            throw new AssertionError("negative fee must fail");
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains("Service fee"), "domain record refuses negative values too");
        }
    }

    private static void checkMissingFile() throws IOException {
        Path directory = Files.createTempDirectory("githungry-missing-pricing-");
        try {
            PricingConfigLoader.load(directory.resolve("missing.properties"));
            throw new AssertionError("missing pricing file must fail");
        } catch (IllegalStateException e) {
            check(e.getMessage().contains("missing.properties") && e.getMessage().contains("repository root"),
                    "missing file error explains path and working directory");
        } finally {
            Files.delete(directory);
        }
    }

    private static void checkSharedDatabase() {
        PricingConfig pricing = Database.getInstance().pricing();
        check(pricing.equals(PricingConfigLoader.load(CONFIG)), "database uses pricing.properties");
        check(Database.getInstance().pricing() == pricing, "pricing is loaded once");
    }

    private static void reject(String key, String value) throws IOException {
        Properties properties = configuration();
        if (value == null) {
            properties.remove(key);
        } else {
            properties.setProperty(key, value);
        }
        try {
            loadFrom(properties);
            throw new AssertionError("invalid pricing value must fail: " + key + "=" + value);
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains(key), "error names the property: " + key);
        }
    }

    private static PricingConfig loadFrom(Properties properties) throws IOException {
        Path file = Files.createTempFile("githungry-pricing-", ".properties");
        try {
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                properties.store(writer, "Pricing configuration for this test only");
            }
            return PricingConfigLoader.load(file);
        } finally {
            Files.delete(file);
        }
    }

    private static Properties configuration() throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(CONFIG, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static int number(Properties properties, String key) {
        return Integer.parseInt(properties.getProperty(key).strip());
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
