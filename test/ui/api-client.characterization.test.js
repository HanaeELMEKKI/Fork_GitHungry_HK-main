import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import vm from "node:vm";

// Characterisation test for ui/dash/api-client.js (refactoring R2). For every route the pages call, it answers
// with a valid body and then with that body changed in one place at a time (a field removed, set to null, to an
// empty string, to a negative or decimal number, to a word, or to an empty list). It also covers network,
// unreadable-JSON, HTTP-error and timeout answers. Each outcome (resolved, or the error message and status) is
// compared with what the phase3 code did (api-client-routes.golden.txt). If an outcome changed, the actual
// outcomes are written to target/api-client-routes.actual.txt so the two files can be compared.
const GOLDEN = new URL("./api-client-routes.golden.txt", import.meta.url);
const ACTUAL = new URL("../../target/api-client-routes.actual.txt", import.meta.url);
const SOURCE = fs.readFileSync(new URL("../../ui/dash/api-client.js", import.meta.url), "utf8");

const restaurant = { name: "Boustan", status: "open" };
const item = { id: "boustan-fries", name: "Fries", priceCents: 500, status: "available" };
const order = { orderId: "7", restaurantName: "Boustan", state: "placed", rejectionReason: null,
    lines: [{ itemName: "Fries", quantity: 2, unitPriceCents: 500 }] };
const identity = { email: "customer@demo.example", role: "customer", restaurantName: "" };
const command = { ok: true, orderId: "7", state: "accepted", eventId: "event-1" };

// One valid answer per route; a path with a query string checks that the query is ignored
const ROUTES = [
    ["POST", "/api/login", { ok: true, user: identity }],
    ["GET", "/api/session", { ok: true, session: { ...identity, role: "restaurant", restaurantName: "Boustan" } }],
    ["GET", "/api/restaurants", { ok: true, restaurants: [restaurant] }],
    ["GET", "/api/menus?restaurant-name=Boustan", { ok: true, restaurant, items: [item] }],
    ["GET", "/api/orders/mine", { ok: true, orders: [order] }],
    ["GET", "/api/orders/restaurant?restaurant-name=Boustan", { ok: true, orders: [order] }],
    ["GET", "/api/history", { ok: true, orders: [], ledger: [] }],
    ["GET", "/api/history/summary?order-id=7", { ok: true, summary: { orderId: "7", lines: [], totalCents: 1000 } }],
    ["GET", "/api/map", { ok: true,
        restaurants: [{ restaurantId: "boustan", name: "Boustan", status: "OPEN", latitude: 45.5, longitude: -73.58 },
            { restaurantId: "closed", name: "Closed Diner", status: "CLOSED", latitude: null, longitude: null }],
        couriers: [{ courierId: "courier@demo.example", dutyStatus: "ON_DUTY", deliveryState: "IDLE",
            latitude: 45.51, longitude: -73.57 }],
        dispatchQueue: [{ orderId: "7", restaurantId: "boustan", queuePosition: 1 }],
        orderCounts: [{ restaurantId: "boustan", queued: 1, preparing: 0, ready: 0 },
            { restaurantId: "closed", queued: 0, preparing: 0, ready: 0 }] }],
    ["GET", "/api/courier/dashboard", { ok: true, courierState: "assigned", dutyStatus: "ON_DUTY", offer: null,
        assignment: { ...order, customerId: "customer@demo.example" } }],
    ["POST", "/api/courier/on-duty", { ok: true }],
    ["POST", "/api/courier/off-duty", { ok: true }],
    ["POST", "/api/orders", command],
    ["POST", "/api/orders/cancel", command],
    ["POST", "/api/orders/offer/accept", { ok: true, orderId: "7", state: "assigned" }],
    ["POST", "/api/menus/status", { ok: true, item }],
    ["POST", "/api/menus/add", { ok: true, item: { ...item, status: "sold_out" } }],
    ["POST", "/api/restaurants/pause", { ok: true, restaurant: { ...restaurant, status: "paused" } }],
    ["POST", "/api/logout", { ok: true }],
    ["POST", "/api/register", { ok: true, anything: null }]
];
const CHANGES = [["removed"], ["null", null], ["empty", ""], ["negative", -1], ["decimal", 1.5], ["word", "x"],
    ["empty list", []]];

// Every field and list entry inside a body, as a list of keys from the top
function paths(value, prefix = []) {
    if (value === null || typeof value !== "object") return [];
    return Object.keys(value).flatMap(function (key) {
        const path = [...prefix, Array.isArray(value) ? Number(key) : key];
        return [path, ...paths(value[key], path)];
    });
}

function changed(body, path, change) {
    const copy = structuredClone(body);
    let parent = copy;
    for (const key of path.slice(0, -1)) parent = parent[key];
    const last = path[path.length - 1];
    if (change.length === 1) {
        if (Array.isArray(parent)) parent.splice(last, 1); else delete parent[last];
    } else {
        parent[last] = change[1];
    }
    return copy;
}

// Loads api-client.js with a fetch that gives one prepared answer, and records timers and fetch calls
function client(answer) {
    const calls = [];
    const timers = [];
    const cleared = [];
    const window = {};
    const fetch = async function (path, options) {
        calls.push({ path, options });
        return answer(options);
    };
    const context = vm.createContext({ window, fetch, URLSearchParams, AbortController,
        setTimeout: function (callback, delay) { timers.push({ callback, delay }); return timers.length; },
        clearTimeout: function (id) { cleared.push(id); } });
    vm.runInContext(SOURCE, context);
    return { api: window.GitHungryApi, calls, timers, cleared };
}

function reply(status, body) {
    return function () {
        return { ok: status >= 200 && status < 300, status, json: async function () {
            if (body instanceof Error) throw body;
            return body;
        } };
    };
}

async function outcome(method, path, answer) {
    const app = client(answer);
    const sent = method === "GET" ? app.api.get(path) : app.api.post(path, { a: "1" });
    let shown;
    try {
        const result = await sent;
        shown = "resolved" + (result === undefined ? " undefined" : "");
    } catch (error) {
        shown = "error " + JSON.stringify(error.message) + (error.status === undefined ? "" : " status=" + error.status);
    }
    const timer = app.timers.map(function (entry) { return entry.delay; }).join(",");
    return shown + " timer=" + timer + " cleared=" + app.cleared.join(",");
}

test("API client answers every route as at phase3", async function () {
    const lines = [];
    for (const [method, path, body] of ROUTES) {
        lines.push(method + " " + path + " valid -> " + await outcome(method, path, reply(200, body)));
        for (const field of paths(body)) {
            for (const change of CHANGES) {
                const answer = reply(200, changed(body, field, change));
                lines.push(method + " " + path + " " + field.join(".") + " " + change[0] + " -> "
                    + await outcome(method, path, answer));
            }
        }
    }

    // Failures that do not depend on the route
    const failures = [
        ["network failure", function () { throw new TypeError("fetch failed"); }],
        ["unreadable JSON 200", reply(200, new SyntaxError("bad json"))],
        ["unreadable JSON 502", reply(502, new SyntaxError("bad json"))],
        ["null body 200", reply(200, null)],
        ["ok false 200", reply(200, { ok: false })],
        ["ok missing 200", reply(200, {})],
        ["ok string 200", reply(200, { ok: "true" })],
        ["ok true 500", reply(500, { ok: true })],
        ["ok false 401", reply(401, { ok: false })],
        ["ok false 403", reply(403, { ok: false })],
        ["ok false 404", reply(404, { ok: false, errors: [] })],
        ["one message 400", reply(400, { ok: false, errors: [{ field: "x", message: "Invalid quantity" }] })],
        ["two messages 200", reply(200, { ok: false, errors: [{ message: "First" }, { message: "Second" }] })],
        ["messages 401", reply(401, { ok: false, errors: [{ message: "Session ended" }] })],
        ["bad error entries 403", reply(403, { ok: false, errors: [null, "text", { message: 3 }, { field: "x" }] })],
        ["mixed error entries 409", reply(409, { ok: false, errors: [{ message: 3 }, { message: "Kept" }] })],
        ["errors not a list 400", reply(400, { ok: false, errors: { message: "Hidden" } })],
        ["empty message 400", reply(400, { ok: false, errors: [{ message: "" }] })]
    ];
    for (const [name, answer] of failures) {
        lines.push("GET /api/restaurants " + name + " -> " + await outcome("GET", "/api/restaurants", answer));
    }

    const actual = lines.join("\n") + "\n";
    const golden = fs.existsSync(GOLDEN) ? fs.readFileSync(GOLDEN, "utf8") : "";
    if (actual !== golden) {
        fs.mkdirSync(new URL(".", ACTUAL), { recursive: true });
        fs.writeFileSync(ACTUAL, actual);
        assert.fail("Outcomes differ from test/ui/api-client-routes.golden.txt; actual outcomes are in "
            + "target/api-client-routes.actual.txt");
    }
    console.log("api-client characterisation passed (" + lines.length + " answers)");
});

test("API client sends GET and POST requests as at phase3", async function () {
    const app = client(reply(200, { ok: true, restaurants: [], restaurant }));
    await app.api.get("/api/restaurants", { "restaurant-name": "Cafe & Co", empty: "" });
    await app.api.get("/api/restaurants");
    await app.api.post("/api/restaurants/unknown", { "item-name": "One" });
    const repeated = new URLSearchParams([["item-name", "One"], ["item-name", "Two"]]);
    await app.api.post("/api/logout", repeated);

    assert.deepEqual(app.calls.map(function (call) { return call.path; }), [
        "/api/restaurants?restaurant-name=Cafe+%26+Co&empty=", "/api/restaurants",
        "/api/restaurants/unknown", "/api/logout"]);
    const options = app.calls.map(function (call) { return call.options; });
    assert.deepEqual(Object.keys(options[0]).sort(), ["cache", "credentials", "method", "signal"]);
    assert.deepEqual(Object.keys(options[2]).sort(), ["body", "credentials", "method", "signal"]);
    assert.equal(options[0].method, "GET");
    assert.equal(options[0].cache, "no-store");
    assert.equal(options[2].method, "POST");
    assert.equal(options[2].body.toString(), "item-name=One");
    assert.deepEqual(options[3].body.getAll("item-name"), ["One", "Two"]);
    for (const option of options) {
        assert.equal(option.credentials, "same-origin");
        assert.equal(option.signal.aborted, false);
    }
    assert.deepEqual(app.timers.map(function (timer) { return timer.delay; }), [15000, 15000, 15000, 15000]);
    assert.deepEqual(app.cleared, [1, 2, 3, 4]);
});

test("API client aborts a request after 15 seconds and reports that the server could not be reached", async function () {
    let signal;
    const app = client(function (options) {
        signal = options.signal;
        return new Promise(function (resolve, reject) {
            signal.addEventListener("abort", function () { reject(new DOMException("aborted", "AbortError")); });
        });
    });
    const sent = app.api.get("/api/restaurants");
    await Promise.resolve();
    assert.equal(app.timers.length, 1);
    assert.equal(app.timers[0].delay, 15000);
    assert.equal(signal.aborted, false);
    app.timers[0].callback();
    assert.equal(signal.aborted, true);
    await assert.rejects(sent, function (error) {
        return error.message === "Could not reach the server. Please try again." && error.status === undefined;
    });
    assert.deepEqual(app.cleared, [1]);
});

test("API client resolves with the same object the server sent", async function () {
    const body = { ok: true, restaurants: [restaurant], extra: "kept" };
    const app = client(reply(200, body));
    assert.equal(await app.api.get("/api/restaurants"), body);
});
