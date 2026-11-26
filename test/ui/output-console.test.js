import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../../", import.meta.url));
const source = fs.readFileSync(path.join(root, "ui/dash/output-console.js"), "utf8");

// Stands in for the tab's sessionStorage, so one store can be shared by two page loads
function memoryStorage() {
    const values = new Map();
    return {
        getItem(key) { return values.has(key) ? values.get(key) : null; },
        setItem(key, value) { values.set(key, String(value)); }
    };
}

// Just the DOM operations the component needs. Any access outside the console fails.
function setup(present = true, storage = undefined) {
    const output = {
        children: [],
        scrollTop: 0,
        get scrollHeight() { return this.children.length * 24; },
        get firstElementChild() { return this.children[0]; },
        appendChild(entry) { this.children.push(entry); },
        get texts() { return this.children.map(function (entry) { return entry.textContent; }); },
        removeChild(entry) { this.children.splice(this.children.indexOf(entry), 1); }
    };
    const document = {
        getElementById(id) {
            assert.equal(id, "output-console");
            return present ? output : null;
        },
        createElement(tag) {
            assert.equal(tag, "li");
            return {
                className: "",
                textContent: "",
                set innerHTML(value) { assert.fail("Messages must not use innerHTML"); }
            };
        }
    };
    // Fixed local clock so the test works in any timezone.
    class Clock {
        getHours() { return 9; }
        getMinutes() { return 5; }
        getSeconds() { return 2; }
    }
    const window = storage ? { sessionStorage: storage } : {};
    vm.runInNewContext(source, { window, document, Date: Clock });
    return { api: window.GitHungryConsole, output };
}

test("loading the component exposes the API without adding messages", function () {
    const { api, output } = setup();
    assert.deepEqual(Object.keys(api), ["logCommand", "logSuccess", "logError", "clear"]);
    assert.equal(output.children.length, 0);
});

test("commands, successes and errors include local timestamps, action and message", function () {
    const { api, output } = setup();
    api.logCommand("PLACE_ORDER", "One item");
    api.logSuccess("PLACE_ORDER", "Order placed");
    api.logError("PLACE_ORDER", "Restaurant is paused");
    assert.deepEqual(output.children.map(function (entry) { return entry.textContent; }), [
        "[09:05:02] COMMAND: PLACE_ORDER - One item",
        "[09:05:02] SUCCESS: PLACE_ORDER - Order placed",
        "[09:05:02] ERROR: PLACE_ORDER - Restaurant is paused"
    ]);
    assert.deepEqual(output.children.map(function (entry) { return entry.className; }),
        ["console-command", "console-success", "console-error"]);
    assert.equal(output.scrollTop, output.scrollHeight);
});

test("only supplied IDs are displayed, including zero", function () {
    const { api, output } = setup();
    api.logSuccess("ACCEPT_ORDER", "Accepted", { orderId: 104, restaurantId: "boustan", eventId: 0 });
    api.logCommand("ACCEPT_ORDER", "Review order", { orderId: 104 });
    api.logError("ACCEPT_ORDER", "Rejected", { eventId: 12 });
    assert.equal(output.children[0].textContent,
        "[09:05:02] SUCCESS: ACCEPT_ORDER - Accepted (Order ID: 104, Restaurant ID: boustan, Event ID: 0)");
    assert.match(output.children[1].textContent, /\(Order ID: 104\)$/);
    assert.match(output.children[2].textContent, /\(Event ID: 12\)$/);
});

test("optional values omit null, undefined and absent event IDs", function () {
    const { api, output } = setup();
    api.logCommand("PLACE_ORDER");
    api.logSuccess("PLACE_ORDER", null, null);
    api.logError("PLACE_ORDER", undefined, { orderId: null, restaurantId: undefined, eventId: "" });
    for (const entry of output.children) {
        assert.doesNotMatch(entry.textContent, /undefined|null|Event ID|Order ID|Restaurant ID/);
    }
});

test("unknown metadata and objects are not serialized", function () {
    const { api, output } = setup();
    api.logError("PLACE_ORDER", "Failed", {
        password: "private-password", token: "private-token", cookie: "private-cookie",
        eventId: { token: "private-token" }
    });
    assert.equal(output.children[0].textContent, "[09:05:02] ERROR: PLACE_ORDER - Failed");
});

test("newest 100 entries remain in caller order and the console scrolls", function () {
    const { api, output } = setup();
    for (let i = 1; i <= 105; i++) {
        api.logCommand("COMMAND_" + i);
        assert.equal(output.scrollTop, output.scrollHeight);
    }
    assert.equal(output.children.length, 100);
    assert.equal(output.children[0].textContent, "[09:05:02] COMMAND: COMMAND_6");
    assert.equal(output.children[99].textContent, "[09:05:02] COMMAND: COMMAND_105");
});

test("HTML-like content in actions, messages and IDs stays literal text", function () {
    const { api, output } = setup();
    const markup = '<img src=x onerror="alert(1)">';
    api.logError(markup, markup, { eventId: markup });
    assert.equal(output.children[0].textContent,
        "[09:05:02] ERROR: " + markup + " - " + markup + " (Event ID: " + markup + ")");
});

test("a missing console is harmless for every public method", function () {
    const { api, output } = setup(false);
    assert.doesNotThrow(function () {
        api.logCommand("PLACE_ORDER");
        api.logSuccess("PLACE_ORDER", "Placed");
        api.logError("PLACE_ORDER", "Failed");
    });
    assert.equal(output.children.length, 0);
});

test("entries carry over to the next page in the same tab", function () {
    const storage = memoryStorage();
    const first = setup(true, storage);
    first.api.logCommand("PLACE_ORDER");
    first.api.logSuccess("PLACE_ORDER", "Order placed", { orderId: 1 });
    const next = setup(true, storage);
    assert.deepEqual(next.output.texts, [
        "[09:05:02] COMMAND: PLACE_ORDER",
        "[09:05:02] SUCCESS: PLACE_ORDER - Order placed (Order ID: 1)"
    ]);
    assert.deepEqual(next.output.children.map(function (entry) { return entry.className; }),
        ["console-command", "console-success"]);
});

test("a page without a console still records entries for the next page", function () {
    const storage = memoryStorage();
    setup(false, storage).api.logSuccess("LOGIN", "Logged in as customer");
    assert.deepEqual(setup(true, storage).output.texts, ["[09:05:02] SUCCESS: LOGIN - Logged in as customer"]);
});

test("a successful reset starts the log over, but a failed one does not", function () {
    const storage = memoryStorage();
    const { api, output } = setup(true, storage);
    api.logCommand("PLACE_ORDER");
    api.logCommand("RESET");
    api.logError("RESET", "This role cannot perform the requested action.");
    assert.equal(output.children.length, 3);
    api.logCommand("RESET");
    api.logSuccess("RESET", "Simulator restored to its initial state");
    assert.deepEqual(output.texts, ["[09:05:02] SUCCESS: RESET - Simulator restored to its initial state"]);
    assert.deepEqual(setup(true, storage).output.texts, output.texts);
});

test("only the newest 100 entries are kept between pages, and bad saved data is ignored", function () {
    const storage = memoryStorage();
    const { api } = setup(true, storage);
    for (let i = 1; i <= 105; i++) api.logCommand("COMMAND_" + i);
    const next = setup(true, storage);
    assert.equal(next.output.children.length, 100);
    assert.equal(next.output.children[0].textContent, "[09:05:02] COMMAND: COMMAND_6");
    storage.setItem("githungry-console", "not json");
    assert.equal(setup(true, storage).output.children.length, 0);
    storage.setItem("githungry-console", JSON.stringify([{ type: "ERROR", content: 5 }, "text", null]));
    assert.equal(setup(true, storage).output.children.length, 0);
});

test("every signed-in page loads the component before page scripts and retains their collapsible console", function () {
    for (const page of ["restaurants", "menus", "my-orders", "restaurant-orders", "restaurant-menu"]) {
        const html = fs.readFileSync(path.join(root, "ui", "dash", page + ".html"), "utf8");
        const scripts = [...html.matchAll(/<script src="([^"]+)"><\/script>/g)].map(function (match) {
            return match[1];
        });
        assert.equal(scripts[0], "output-console.js", page);
        assert.equal(scripts.filter(function (name) { return name === "output-console.js"; }).length, 1);
        assert.equal((html.match(/id="output-console"/g) || []).length, 1);
        assert.match(html, /<details class="console-panel">\s*<summary>Output console<\/summary>\s*<ul class="output-console" id="output-console"><\/ul>\s*<\/details>/);
    }
});

test("login and register load the component so their commands reach the next page", function () {
    for (const page of ["login", "register"]) {
        const html = fs.readFileSync(path.join(root, "ui", "dash", page + ".html"), "utf8");
        const scripts = [...html.matchAll(/<script src="([^"]+)"><\/script>/g)].map(function (match) {
            return match[1];
        });
        assert.equal(scripts[0], "output-console.js", page);
    }
});
