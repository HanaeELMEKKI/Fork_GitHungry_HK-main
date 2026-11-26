package technicalservices.config;

import domain.pricing.PricingConfig;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

// Reads the fees and the small-order surcharge, so no price is written into the code.
public final class PricingConfigLoader {

    private PricingConfigLoader() {}

    public static PricingConfig load(Path path) {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot read pricing configuration at " + path
                    + ". Check the file and run from the repository root.");
        }
        return new PricingConfig(
                cents(properties, "pricing.deliveryFeeCents"),
                cents(properties, "pricing.serviceFeeCents"),
                cents(properties, "pricing.smallOrderThresholdCents"),
                cents(properties, "pricing.smallOrderSurchargeCents"));
    }

    private static int cents(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw invalid(key, "required property is missing or blank");
        }
        try {
            int cents = Integer.parseInt(value.strip());
            if (cents >= 0) {
                return cents;
            }
        } catch (NumberFormatException e) {
            // Same message for text, decimals like 3.99, and numbers too large for an int.
        }
        throw invalid(key, "must be a whole number of cents, 0 or more");
    }

    private static IllegalArgumentException invalid(String key, String reason) {
        return new IllegalArgumentException("Invalid pricing property '" + key + "': " + reason + ".");
    }
}
