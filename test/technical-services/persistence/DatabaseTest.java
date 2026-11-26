package technicalservices.persistence;

// Checks that every caller gets the same database.
//
// Run from the repository root:
//   javac -d target technical-services/persistence/*.java test/technical-services/persistence/*.java
//   java -cp target technicalservices.persistence.DatabaseTest
public final class DatabaseTest {

    private DatabaseTest() {}

    public static void main(String[] args) {
        check(Database.getInstance() != null, "database is created");
        check(Database.getInstance() == Database.getInstance(), "there is only one database");
        check(Database.getInstance().orders() != null, "database has an order store");

        System.out.println("DatabaseTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
