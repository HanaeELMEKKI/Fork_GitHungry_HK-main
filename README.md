# Montreal Eats

## Platform requirements

- JDK 21
- Windows, macOS, or Linux
- A modern web browser

## Compile

To compile the app, run the build command from the repository root.

Windows PowerShell:

```powershell
.\mvnw.cmd clean package
```

macOS or Linux:

```sh
./mvnw clean package
```

The packaged application is created at `target/githungry-0.0.1-SNAPSHOT.jar`.

## Deploy and start

To deploy the application:

Copy `target/githungry-0.0.1-SNAPSHOT.jar`, `ui/`, `technical-services/config/seed.properties`, and `technical-services/config/pricing.properties` to the host, preserving that directory layout. Start the app from the directory containing `target/`, `ui/`, and `technical-services/`.

Start the application on the host:

```sh
java -jar target/githungry-0.0.1-SNAPSHOT.jar
```

By default, the server listens on `127.0.0.1:8080`. Open `http://localhost:8080/` on that host. The port can be modified if needed (in case port 8080 is already being used, for example).

```sh
java -jar target/githungry-0.0.1-SNAPSHOT.jar --server.port=9090
```

Then open `http://localhost:9090/`.

## Run with Docker

With Docker installed, build and start the app from the repository root (no local JDK needed):

```sh
docker compose up --build
```

Then open `http://localhost:8080/`. If port 8080 is taken on the host, change the left side of the `ports` mapping in `docker-compose.yml` (for example `"9090:8080"`). Stop it with `docker compose down`.

## Demo platform

The repository includes `demo/compose.yaml` and a publish workflow for the platform. The app is a
single public image: it serves the UI and `/api/*` endpoints on port 8080, and uses seeded
in-memory demo data for each container instance.

## Tests

Run every test from the repository root:

```sh
./mvnw test
```

The frontend tests in `test/ui` use Node's built-in test runner (Node 18 or newer):

```sh
node --test test/ui/*.test.js
```

### Characterisation tests (Phase IV)

Before each refactoring, a test pins down what the code does at that point. The test must pass on the commit before the refactoring and on the refactoring commit itself. To check one refactoring, check out each of the two commits and run its test:

| Refactoring                                                                    | Command                                                   |
| ------------------------------------------------------------------------------ | --------------------------------------------------------- |
| R1: `RegOrdIntegration`                                                        | `./mvnw test -Dtest=RegOrdRoutesCharacterizationTest`     |
| R2: `request` in `ui/dash/api-client.js`                                       | `node --test test/ui/api-client.characterization.test.js` |
| R3: `SeedDataLoader.load()` in `technical-services/config/SeedDataLoader.java` | `./mvnw test -Dtest=SeedDataLoaderCharacterizationTest`   |

`RegOrdRoutesCharacterizationTest` sends the same requests to every order, restaurant and menu route, for every role, and compares each status and JSON body with `test/technical-services/web/regord-routes.golden.txt`. If an answer changed, the new answers are written to `target/regord-routes.actual.txt` so the two files can be compared.

`api-client.characterization.test.js` answers every route the pages call with a valid body, then with that body changed in one place at a time, plus network, unreadable-JSON, HTTP-error and timeout answers. It compares each outcome with `test/ui/api-client-routes.golden.txt`; if one changed, the new outcomes are written to `target/api-client-routes.actual.txt`.

`SeedDataLoaderCharacterizationTest` uses temporary seed files to protect both public overloads, loaded fields and password semantics, validation errors and precedence, repository conflicts, insertion order and partial writes after persistence failures. Existing seed, location and reset regression tests complement this R3 baseline. Run it from the repository root before and after R3.

## Seeded demo accounts

Demo accounts are seeded in `technical-services/config/seed.properties` and allow for easy testing of the app through the different roles.

| Role              | Email                      | Password               |
| ----------------- | -------------------------- | ---------------------- |
| Customer          | `customer@demo.example`    | `customer-demo-343`    |
| Restaurant staff  | `restaurant@demo.example`  | `restaurant-demo-343`  |
| Courier           | `courier@demo.example`     | `courier-demo-343`     |
| Courier           | `courier.two@demo.example` | `courier-two-demo-343` |
| Platform operator | `operator@demo.example`    | `operator-demo-343`    |

## Pricing

Fees are read from `technical-services/config/pricing.properties` when the app starts, so they can be changed without touching the code. All values are in cents.

| Setting               | Value                                                 |
| --------------------- | ----------------------------------------------------- |
| Delivery fee          | $3.99                                                 |
| Service fee           | $2.00                                                 |
| Small-order surcharge | $2.50 when the order lines add up to less than $15.00 |
