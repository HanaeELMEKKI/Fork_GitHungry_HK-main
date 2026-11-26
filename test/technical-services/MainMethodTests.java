package technicalservices;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import technicalservices.persistence.Database;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

// Runs every main-method test under test/ (a *Test.java that does not use JUnit) as its own dynamic test.
// Each runs in a fresh class loader, so it starts with its own Database and order list, as if it ran alone.
class MainMethodTests {

    @TestFactory
    Stream<DynamicTest> mainMethodTests() throws IOException {
        // Only the project's classes are reloaded; main-method tests use nothing beyond them and the JDK
        URL[] classpath = {
                Database.class.getProtectionDomain().getCodeSource().getLocation(),
                MainMethodTests.class.getProtectionDomain().getCodeSource().getLocation()};
        List<Path> tests;
        try (Stream<Path> files = Files.walk(Path.of("test"))) {
            tests = files.filter(file -> file.getFileName().toString().endsWith("Test.java"))
                    .filter(file -> !read(file).contains("org.junit"))
                    .sorted()
                    .toList();
        }
        return tests.stream().map(file -> {
            String className = className(file);
            return DynamicTest.dynamicTest(className, () -> run(className, classpath));
        });
    }

    private static void run(String className, URL[] classpath) throws Throwable {
        try (URLClassLoader loader = new URLClassLoader(classpath, ClassLoader.getPlatformClassLoader())) {
            try {
                loader.loadClass(className).getMethod("main", String[].class).invoke(null, (Object) new String[0]);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
    }

    // The package comes from the source, since test/ folder names do not always match packages
    private static String className(Path file) {
        String name = file.getFileName().toString().replaceFirst("\\.java$", "");
        return read(file).lines()
                .filter(line -> line.startsWith("package "))
                .map(line -> line.substring("package ".length()).replace(";", "").strip() + "." + name)
                .findFirst()
                .orElse(name);
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
