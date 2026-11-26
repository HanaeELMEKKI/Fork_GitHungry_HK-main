import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import vm from "node:vm";

const source = function (file) { return fs.readFileSync(new URL("../../ui/dash/" + file, import.meta.url), "utf8"); };

// Only the DOM operations used by these pages. HTML fixtures come from the real page files.
class Element {
    constructor(tag) {
        this.tagName = tag;
        this.children = [];
        this.attributes = {};
        this.dataset = {};
        this.listeners = {};
        this.className = "";
        this.style = {};
        this.value = "";
        this.hidden = false;
        this.disabled = false;
        this.text = "";
    }
    set innerHTML(value) { assert.fail("Untrusted content must not use innerHTML"); }
    set textContent(value) { this.text = String(value); this.replaceChildren(); }
    get textContent() { return this.text + this.children.map(function (child) { return child.textContent; }).join(""); }
    get classList() { return {
        add: (value) => { this.className += " " + value; },
        toggle: (value, enabled) => {
            const classes = this.className.split(/\s+/).filter(Boolean).filter(function (item) { return item !== value; });
            if (enabled) classes.push(value);
            this.className = classes.join(" ");
        }
    }; }
    appendChild(child) { child.parent = this; this.children.push(child); return child; }
    append(...children) { children.forEach((child) => this.appendChild(child)); }
    replaceChildren(...children) { this.children.forEach(function (child) { child.parent = null; }); this.children = []; this.append(...children); }
    remove() { if (this.parent) this.parent.children.splice(this.parent.children.indexOf(this), 1); this.parent = null; }
    setAttribute(key, value) {
        this.attributes[key] = value;
        if (key === "class") this.className = value;
        else if (key.startsWith("data-")) this.dataset[key.slice(5).replace(/-([a-z])/g, (_, letter) => letter.toUpperCase())] = value;
        else if (key === "style") this.style.cssText = value;
        else this[key] = value;
    }
    getAttribute(key) { return this.attributes[key]; }
    matches(selector) {
        const attributes = [...selector.matchAll(/\[([^=\]]+)(?:="([^"]*)")?\]/g)];
        let simple = selector.replace(/\[[^\]]+\]/g, "");
        const tag = simple.match(/^[\w-]+/);
        if (tag && this.tagName !== tag[0]) return false;
        const id = simple.match(/#([\w-]+)/);
        if (id && this.id !== id[1]) return false;
        for (const match of simple.matchAll(/\.([\w-]+)/g)) if (!this.className.split(/\s+/).includes(match[1])) return false;
        return attributes.every(([_, key, value]) => {
            const actual = key.startsWith("data-") ? this.dataset[key.slice(5).replace(/-([a-z])/g, (_, letter) => letter.toUpperCase())] : this[key];
            return value === undefined ? actual !== undefined : actual === value;
        });
    }
    querySelectorAll(selector) {
        const all = this.children.flatMap(function descend(child) { return [child, ...child.children.flatMap(descend)]; });
        return all.filter(function (node) {
            return selector.split(",").some(function (part) {
                const pieces = part.trim().split(/\s+/);
                if (!node.matches(pieces.pop())) return false;
                let parent = node.parent;
                while (pieces.length && parent) {
                    if (parent.matches(pieces[pieces.length - 1])) pieces.pop();
                    parent = parent.parent;
                }
                return pieces.length === 0;
            });
        });
    }
    querySelector(selector) { return this.querySelectorAll(selector)[0] || null; }
    closest(selector) { return this.matches(selector) ? this : this.parent?.closest(selector) || null; }
    addEventListener(type, listener) { (this.listeners[type] ||= []).push(listener); }
    async fire(type, target = this) {
        const event = { target, preventDefault() {} };
        let node = this;
        const tasks = [];
        while (node) {
            for (const listener of node.listeners[type] || []) tasks.push(listener(event));
            node = node.parent;
        }
        await Promise.all(tasks);
        await settle();
    }
    reset() { this.querySelectorAll("input, textarea").forEach(function (node) { node.value = ""; }); }
}

function documentFor(page) {
    const document = new Element("document");
    const stack = [document];
    const html = source(page + ".html").replace(/<!--[\s\S]*?-->/g, "");
    const voidTags = ["input", "img", "meta", "link", "br", "path", "circle", "line"];
    for (const match of html.matchAll(/<\/?([\w-]+)([^>]*)>|([^<]+)/g)) {
        if (match[3]) { stack.at(-1).text += match[3]; continue; }
        if (match[0].startsWith("</")) { if (stack.length > 1) stack.pop(); continue; }
        const node = new Element(match[1]);
        for (const attr of match[2].matchAll(/([\w-]+)(?:="([^"]*)")?/g)) {
            const value = attr[2] ?? true;
            node.setAttribute(attr[1], value);
        }
        stack.at(-1).appendChild(node);
        if (!voidTags.includes(match[1]) && !match[0].endsWith("/>")) stack.push(node);
    }
    document.createElement = function (tag) { return new Element(tag); };
    document.createTextNode = function (text) { const node = new Element("text"); node.textContent = text; return node; };
    document.getElementById = function (id) { return document.querySelector("#" + id); };
    return document;
}

const settle = async function () { for (let i = 0; i < 8; i++) await new Promise(setImmediate); };
const identity = function (role = "customer") { return { email: role + "@example.com", role, restaurantName: role === "restaurant" ? "Actual Cafe" : "" }; };
const menu = function () { return { ok: true, restaurant: { name: "Actual Cafe", status: "open" }, items: [
    { id: "side", name: '<b>Fresh side</b>', priceCents: 1299, status: "available" },
    { id: "drink", name: "Drink", priceCents: 250, status: "available" },
    { id: "sold", name: "Sold item", priceCents: 499, status: "sold_out" }
] }; };
const order = function (id, state) { return { orderId: String(id), state, restaurantName: "Actual Cafe", rejectionReason: state === "rejected" ? "<img src=x>" : "", lines: [{ itemName: "Side", quantity: 2, unitPriceCents: 1299 }] }; };

function setup(page, role = "customer", search = "?restaurant-name=Actual+Cafe", transport) {
    const document = documentFor(page);
    const requests = [];
    const logs = [];
    const navigations = [];
    const replies = new Map();
    const state = { orders: [], menu: menu(), history: { ok: true, orders: [], ledger: [] },
        courier: { ok: true, courierState: "idle", dutyStatus: "ON_DUTY", offer: null, assignment: null } };
    const lifecycle = new Map();
    const timers = new Map();
    let nextTimer = 0;
    const window = { location: { search, assign: (url) => navigations.push(url), reload: () => navigations.push("reload") }, GitHungryConsole: {},
        addEventListener: (type, listener) => lifecycle.set(type, listener) };
    for (const kind of ["Command", "Success", "Error"]) window.GitHungryConsole["log" + kind] = (...args) => logs.push([kind, ...args]);
    function answer(path, data, status = 200) {
        if (!replies.has(path)) replies.set(path, []);
        replies.get(path).push({ data, status });
    }
    const fetch = async function (path, options) {
        requests.push({ path, options, body: options.body });
        const route = path.split("?")[0];
        let reply = replies.get(route)?.shift();
        if (reply?.data instanceof Promise) reply.data = await reply.data;
        if (reply?.data instanceof Error) throw reply.data;
        if (!reply) {
            const defaults = {
                "/api/session": { ok: true, session: identity(role) },
                "/api/login": { ok: true, user: identity(role) },
                "/api/logout": { ok: true }, "/api/register": { ok: true },
                "/api/restaurants": { ok: true, restaurants: [{ name: "Actual Cafe", status: "open" }] },
                "/api/menus": state.menu,
                "/api/history": state.history,
                "/api/courier/dashboard": state.courier,
                "/api/courier/on-duty": { ok: true }, "/api/courier/off-duty": { ok: true },
                "/api/orders/mine": { ok: true, orders: state.orders },
                "/api/orders/restaurant": { ok: true, orders: state.orders },
                "/api/map": { ok: true,
                    restaurants: [{ restaurantId: "Actual Cafe", name: "Actual Cafe", status: "OPEN", latitude: 45.50, longitude: -73.58 }],
                    couriers: [
                        { courierId: "courier@example.com", dutyStatus: "ON_DUTY", deliveryState: "IDLE", latitude: 45.51, longitude: -73.57, assignedOrderId: null },
                        { courierId: "courier.two@example.com", dutyStatus: "ON_DUTY", deliveryState: "ASSIGNED", latitude: 45.49, longitude: -73.59, assignedOrderId: "7" }
                    ], dispatchQueue: [], orderCounts: [{ restaurantId: "Actual Cafe", queued: 0, preparing: 0, ready: 0 }] }
            };
            reply = { data: defaults[route] ?? { ok: true, orderId: "42", state: "placed", eventId: "stored-event" }, status: 200 };
        }
        return { ok: reply.status >= 200 && reply.status < 300, status: reply.status, json: async function () {
            if (reply.data === "malformed") throw new SyntaxError("invalid JSON");
            return reply.data;
        } };
    };
    const context = vm.createContext({ window, document, fetch: transport || fetch, URLSearchParams, AbortController,
        setTimeout: function (reader, delay) { if (delay !== 5000) return setTimeout(reader, delay); const id = ++nextTimer; timers.set(id, reader); return id; },
        clearTimeout: function (id) { if (timers.has(id)) timers.delete(id); else clearTimeout(id); } });
    const run = function (name) { return vm.runInContext(source(name + ".js"), context); };
    run("api-client");
    return { document, requests, logs, navigations, answer, state, api: window.GitHungryApi,
        get dashboard() { return window.GitHungryDashboard; }, get page() { return window.GitHungryPage; },
        timers,
        async poll() { const entry = timers.entries().next().value; if (entry) { timers.delete(entry[0]); await entry[1](); } },
        lifecycle(type) { lifecycle.get(type)?.({}); },
        async start() { if (!["login", "register"].includes(page)) run("session-helper"); await run(page); },
        node(id) { return document.getElementById(id); } };
}

test("API client encodes queries and repeated form parameters with same-origin credentials", async function () {
    const app = setup("login");
    await app.api.get("/api/menus", { "restaurant-name": "Cafe & Co" });
    const body = new URLSearchParams(); body.append("item-name", "One"); body.append("item-name", "Two");
    await app.api.post("/api/orders", body);
    assert.equal(app.requests[0].path, "/api/menus?restaurant-name=Cafe+%26+Co");
    assert.deepEqual(app.requests[1].body.getAll("item-name"), ["One", "Two"]);
    assert.equal(app.requests[0].options.credentials, "same-origin");
});

test("API client rejects business, HTTP, network, malformed and incomplete responses", async function () {
    const app = setup("login");
    for (const [reply, status, message] of [
        [{ ok: false, errors: [{ message: "Invalid quantity" }] }, 200, /Invalid quantity/],
        [{ ok: false }, 403, /not allowed/], [{ ok: false }, 401, /log in/],
        ["malformed", 500, /unreadable/], [new Error("offline"), 0, /reach the server/],
        [{ ok: true }, 200, /incomplete/], [null, 200, /request failed/]
    ]) {
        app.answer("/api/orders", reply, status);
        await assert.rejects(app.api.post("/api/orders"), message);
    }
});

test("map uses geographic courier data and refresh replaces markers by stable courier ID", async function () {
    const app = setup("map", "operator", "");
    await app.start();
    let markers = app.document.querySelectorAll(".marker-courier");
    assert.deepEqual(markers.map(function (marker) { return marker.dataset.courier; }),
        ["courier@example.com", "courier.two@example.com"]);
    assert.match(markers[0].title, /45\.51, -73\.57/);

    app.answer("/api/reset", { ok: true });
    app.answer("/api/map", { ok: true,
        restaurants: [{ restaurantId: "Actual Cafe", name: "Actual Cafe", status: "OPEN", latitude: 45.50, longitude: -73.58 }],
        couriers: [{ courierId: "courier@example.com", dutyStatus: "ON_DUTY", deliveryState: "CARRYING",
            latitude: 45.52, longitude: -73.56, assignedOrderId: "8" }], dispatchQueue: [], orderCounts: [{ restaurantId: "Actual Cafe", queued: 0, preparing: 0, ready: 0 }] });
    await app.node("reset-btn").fire("click");
    markers = app.document.querySelectorAll(".marker-courier");
    assert.equal(markers.length, 1);
    assert.equal(markers[0].dataset.courier, "courier@example.com");
    assert.match(markers[0].title, /carrying.*45\.52, -73\.56/);
});

test("map extremes have safe padding, readable courier labels and inward anchoring", async function () {
    const app = setup("map", "customer");
    app.answer("/api/map", { ok: true, restaurants: [
        { restaurantId: "west", name: "West Kitchen", status: "OPEN", latitude: 45, longitude: -74 },
        { restaurantId: "east", name: "East Kitchen with a long actual name", status: "OPEN", latitude: 46, longitude: -73 }
    ], couriers: [{ courierId: "long.courier.identifier@demo.example", dutyStatus: "ON_DUTY", deliveryState: "IDLE", latitude: 45.5, longitude: -73.5 }], dispatchQueue: [],
        orderCounts: ["west", "east"].map(restaurantId => ({ restaurantId, queued: 0, preparing: 0, ready: 0 })) });
    await app.start();
    const west = app.document.querySelector('[data-restaurant="west"]');
    const east = app.document.querySelector('[data-restaurant="east"]');
    assert.ok(parseFloat(west.style.left) >= 18);
    assert.ok(parseFloat(east.style.left) <= 82);
    assert.ok(parseFloat(west.style.top) > parseFloat(east.style.top), "north stays above south");
    assert.match(east.className, /label-left/);
    const courier = app.document.querySelector(".marker-courier");
    assert.ok(courier.querySelector(".marker-label").textContent.length < courier.title.length);
    assert.doesNotMatch(courier.querySelector(".marker-label").textContent, /@demo\.example/);
    assert.match(courier.title, /long\.courier\.identifier@demo\.example/);
    assert.match(east.querySelector(".marker-label").textContent, /East Kitchen with a long actual name/);
});

test("map handles identical coordinates and ignores invalid locations in bounds", async function () {
    const app = setup("map", "customer");
    const originalGet = app.api.get;
    app.api.get = function (path, parameters) {
        if (path !== "/api/map") return originalGet(path, parameters);
        return Promise.resolve({ ok: true, restaurants: [
            { restaurantId: "one", name: "One", status: "OPEN", latitude: 45.5, longitude: -73.5 },
            { restaurantId: "two", name: "Two", status: "OPEN", latitude: 45.5, longitude: -73.5 },
            { restaurantId: "invalid", name: "Invalid", status: "OPEN", latitude: 1000, longitude: -73.5 },
            { restaurantId: "null", name: "Unlocated", status: "OPEN", latitude: null, longitude: null }
        ], couriers: [], dispatchQueue: [], orderCounts: ["one", "two", "invalid", "null"].map(restaurantId => ({ restaurantId, queued: 0, preparing: 0, ready: 0 })) });
    };
    await app.start();
    const markers = app.document.querySelectorAll(".marker");
    assert.equal(markers.length, 2);
    markers.forEach(marker => assert.deepEqual([marker.style.left, marker.style.top], ["50%", "50%"]));
});

test("map legends occupy their own area and menu navigation matches the other customer pages", function () {
    const map = documentFor("map");
    assert.equal(map.querySelector(".map-canvas").querySelectorAll(".map-legend").length, 0);
    assert.equal(map.querySelector(".map-legends").querySelectorAll(".map-legend").length, 2);
    for (const page of ["menus", "restaurants", "my-orders", "history", "map"]) {
        const nav = documentFor(page).querySelector(".topbar-nav");
        const customerLinks = nav.querySelectorAll("a").filter(link => !link.dataset.for || link.dataset.for === "customer");
        assert.deepEqual(customerLinks.map(link => link.href), ["map.html", "restaurants.html", "my-orders.html", "history.html"]);
    }
    assert.equal(documentFor("menus").querySelector(".topbar-nav .active").href, "restaurants.html");
});

test("map label placement keeps measured labels inside narrow maps and separates coincident locations", async function () {
    const app = setup("map", "customer");
    app.answer("/api/map", { ok: true, restaurants: ["one", "two", "three"].map(id => ({
        restaurantId: id, name: id + " Kitchen", status: "OPEN", latitude: 45.5, longitude: -73.5
    })), couriers: [], dispatchQueue: [], orderCounts: ["one", "two", "three"].map(restaurantId => ({ restaurantId, queued: 0, preparing: 0, ready: 0 })) });
    await app.start();
    const canvas = app.document.querySelector(".map-canvas");
    canvas.clientWidth = 356; canvas.clientHeight = 480;
    const markers = canvas.querySelectorAll(".marker");
    markers.forEach(marker => {
        const label = marker.querySelector(".marker-label");
        label.offsetWidth = 160; label.offsetHeight = 40;
    });
    await app.node("labels-toggle").fire("change");
    function boxes() {
        return markers.map(marker => {
            const label = marker.querySelector(".marker-label");
            const x = parseFloat(marker.style.left) * canvas.clientWidth / 100 - 11 + parseFloat(label.style.left);
            const y = parseFloat(marker.style.top) * canvas.clientHeight / 100 - 11 + parseFloat(label.style.top);
            assert.ok(x >= 8 && x + label.offsetWidth <= canvas.clientWidth - 8);
            assert.ok(y >= 8 && y + label.offsetHeight <= canvas.clientHeight - 8);
            assert.deepEqual([marker.style.left, marker.style.top], ["50%", "50%"], "dots are never shuffled");
            for (const dot of markers) {
                const dx = parseFloat(dot.style.left) * canvas.clientWidth / 100;
                const dy = parseFloat(dot.style.top) * canvas.clientHeight / 100;
                assert.ok(x + label.offsetWidth <= dx - 15 || x >= dx + 15
                    || y + label.offsetHeight <= dy - 15 || y >= dy + 15, "labels avoid marker dots");
            }
            return { x, y, w: label.offsetWidth, h: label.offsetHeight };
        });
    }
    const placed = boxes();
    placed.forEach((a, i) => placed.slice(i + 1).forEach(b => {
        assert.ok(a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + a.h <= b.y || b.y + b.h <= a.y);
    }));
    canvas.clientWidth = 600;
    app.lifecycle("resize"); boxes();
    app.node("labels-toggle").checked = false;
    await app.node("labels-toggle").fire("change");
    assert.ok(markers.every(marker => marker.querySelector(".marker-label").hidden));
});

test("couriers with the same local identifier stay distinguishable after refresh reorders them", async function () {
    const app = setup("map", "customer");
    const data = { ok: true, restaurants: [], couriers: ["alex@one.example", "alex@two.example"].map(courierId => ({
        courierId, dutyStatus: "ON_DUTY", deliveryState: "IDLE", latitude: 45.5, longitude: -73.5
    })), dispatchQueue: [], orderCounts: [] };
    app.answer("/api/map", data); await app.start();
    const identities = () => Object.fromEntries(app.document.querySelectorAll(".marker-courier").map(marker =>
        [marker.dataset.courier, marker.querySelector(".marker-label").textContent]));
    const before = identities();
    assert.notEqual(before["alex@one.example"], before["alex@two.example"]);
    app.answer("/api/map", { ...data, couriers: data.couriers.slice().reverse() });
    await app.dashboard.refresh(["map"]);
    assert.deepEqual(identities(), before);
});

test("map statistics and marker bands use preparation counts separately from courier dispatch waiting", async function () {
    const app = setup("map", "operator");
    app.answer("/api/map", mapData()); await app.start();
    const values = () => ["queued", "preparing", "ready"].map(key => app.node("stat-" + key).textContent);
    assert.deepEqual(values(), ["-", "-", "-"]);
    ["queued", "preparing", "ready"].forEach(key => assert.equal(app.node("stat-" + key).closest(".stat").hidden, false));
    await app.document.querySelector(".marker[data-restaurant]").fire("click");
    assert.deepEqual(values(), ["2", "1", "3"]);
    assert.match(app.document.querySelector(".marker-label").textContent, /2 queued/);
    assert.match(app.node("restaurant-detail").textContent, /1 awaiting courier dispatch/);
    assert.ok(app.document.querySelector(".dot-short"));
    const updated = mapData(); updated.dispatchQueue = [];
    updated.orderCounts = [{ restaurantId: "r-actual", queued: 6, preparing: 0, ready: 2 }];
    app.answer("/api/map", updated); await app.dashboard.refresh(["map"]);
    assert.deepEqual(values(), ["6", "0", "2"]);
    assert.ok(app.document.querySelector(".marker .dot-long"));
    assert.match(app.document.querySelector(".marker-label").textContent, /6 queued/);
    assert.match(app.node("restaurant-detail").textContent, /0 awaiting courier dispatch/);
    const emptyOrders = mapData(); emptyOrders.orderCounts = [{ restaurantId: "r-actual", queued: 0, preparing: 0, ready: 0 }];
    app.answer("/api/map", emptyOrders); await app.poll();
    assert.deepEqual(values(), ["0", "0", "0"]);
    await app.node("restaurant-detail").querySelector(".detail-close").fire("click");
    assert.deepEqual(values(), ["-", "-", "-"]);
    await app.document.querySelector(".marker[data-restaurant]").fire("click");
    app.answer("/api/map", { ok: true, restaurants: [], couriers: [], dispatchQueue: [], orderCounts: [] });
    await app.dashboard.refresh(["map"]);
    assert.deepEqual(values(), ["-", "-", "-"]);
});

test("courier display numbers use all stable IDs and do not shift when another courier goes offline", async function () {
    const app = setup("map", "customer");
    const data = mapData();
    data.couriers = ["z", "a", "m"].map((id, index) => ({ courierId: id + "@demo.example", dutyStatus: "ON_DUTY",
        deliveryState: ["IDLE", "ASSIGNED", "CARRYING"][index], latitude: 45.5 + index / 100, longitude: -73.5, assignedOrderId: null }));
    app.answer("/api/map", data); await app.start();
    function labels() {
        return Object.fromEntries(app.document.querySelectorAll(".marker-courier").map(marker => {
            assert.match(marker.title, new RegExp(marker.dataset.courier));
            assert.equal(marker.getAttribute("aria-label"), marker.title);
            return [marker.dataset.courier, marker.querySelector(".marker-label").textContent];
        }));
    }
    assert.deepEqual(labels(), { "z@demo.example": "Courier 3 · idle", "a@demo.example": "Courier 1 · assigned", "m@demo.example": "Courier 2 · carrying" });
    assert.ok(app.document.querySelector(".marker-courier .courier-idle"));
    assert.ok(app.document.querySelector(".marker-courier .courier-assigned"));
    assert.ok(app.document.querySelector(".marker-courier .courier-carrying"));
    data.couriers[1] = { ...data.couriers[1], dutyStatus: "OFF_DUTY", deliveryState: "OFFLINE" };
    app.answer("/api/map", { ...data, couriers: data.couriers.slice().reverse() }); await app.poll();
    assert.deepEqual(labels(), { "z@demo.example": "Courier 3 · idle", "m@demo.example": "Courier 2 · carrying" });
});

test("map count validation rejects missing, malformed, negative, fractional and duplicate summaries", async function () {
    const app = setup("map");
    for (const counts of [undefined, null, {}, [], [null], [{ restaurantId: "", queued: 0, preparing: 0, ready: 0 }],
        [{ restaurantId: "other", queued: 0, preparing: 0, ready: 0 }],
        [{ restaurantId: "r-actual", queued: -1, preparing: 0, ready: 0 }],
        [{ restaurantId: "r-actual", queued: 1.5, preparing: 0, ready: 0 }],
        [{ restaurantId: "r-actual", queued: 0, preparing: "0", ready: 0 }],
        [{ restaurantId: "r-actual", queued: 0, preparing: -1, ready: 0 }],
        [{ restaurantId: "r-actual", queued: 0, preparing: 0, ready: -1 }],
        [{ restaurantId: "r-actual", queued: 0, preparing: 0, ready: 0.5 }],
        [mapData().orderCounts[0], mapData().orderCounts[0]]]) {
        app.answer("/api/map", { ...mapData(), orderCounts: counts });
        await assert.rejects(app.api.get("/api/map"), /incomplete/);
    }
    app.answer("/api/map", mapData());
    assert.equal((await app.api.get("/api/map")).orderCounts[0].ready, 3);
});

test("map failed refresh keeps the last confirmed counts, reports the error and recovers on the next poll", async function () {
    const app = setup("map", "operator"); app.answer("/api/map", mapData()); await app.start();
    await app.document.querySelector(".marker[data-restaurant]").fire("click");
    app.answer("/api/map", new Error("network unavailable")); await app.poll();
    assert.equal(app.node("stat-queued").textContent, "2");
    assert.equal(app.node("restaurant-detail").querySelector(".pause-btn").disabled, true);
    assert.match(app.node("page-message").textContent, /Could not reach/);
    const updated = mapData(); updated.orderCounts[0].queued = 4;
    app.answer("/api/map", updated); await app.poll();
    assert.equal(app.node("stat-queued").textContent, "4");
    assert.equal(app.node("restaurant-detail").querySelector(".pause-btn").disabled, false);
    assert.equal(app.node("page-message").textContent, "");
});

test("map preparation queue bands use every boundary and selection switches all three cards", async function () {
    const app = setup("map", "customer");
    for (const [queued, status, band] of [[0, "OPEN", "short"], [2, "OPEN", "short"],
        [3, "OPEN", "building"], [5, "OPEN", "building"], [6, "OPEN", "long"], [0, "PAUSED", "long"]]) {
        const data = mapData(status);
        data.restaurants.push({ restaurantId: "empty", name: "Empty Kitchen", status: "OPEN", latitude: 45.6, longitude: -73.6 });
        data.orderCounts = [{ restaurantId: "r-actual", queued, preparing: 2, ready: 4 },
            { restaurantId: "empty", queued: 0, preparing: 0, ready: 0 }];
        app.answer("/api/map", data);
        if (!app.dashboard) await app.start();
        else await app.dashboard.refresh(["map"]);
        const marker = app.document.querySelector('[data-restaurant="r-actual"]');
        assert.ok(marker.querySelector(".dot-" + band));
        assert.match(marker.querySelector(".marker-label").textContent, new RegExp(queued + " queued"));
        await marker.fire("click");
        const values = () => ["queued", "preparing", "ready"].map(key => app.node("stat-" + key).textContent);
        assert.deepEqual(values(), [String(queued), "2", "4"]);
        await app.document.querySelector('[data-restaurant="empty"]').fire("click");
        assert.deepEqual(values(), ["0", "0", "0"]);
    }
});

test("map slow poll cannot restore old counts after reset or overlap its replacement read", async function () {
    const app = setup("map", "operator"); app.answer("/api/map", mapData()); await app.start();
    await app.document.querySelector(".marker[data-restaurant]").fire("click");
    let release; app.answer("/api/map", new Promise(resolve => { release = resolve; }));
    const polling = app.poll(); await settle();
    const reads = app.requests.filter(request => request.path === "/api/map").length;
    const resetData = mapData(); resetData.dispatchQueue = [];
    resetData.orderCounts = [{ restaurantId: "r-actual", queued: 0, preparing: 0, ready: 0 }];
    app.answer("/api/map", resetData);
    const resetting = app.node("reset-btn").fire("click"); await settle();
    assert.equal(app.requests.filter(request => request.path === "/api/map").length, reads);
    const oldData = mapData(); oldData.orderCounts[0].queued = 99;
    release(oldData); await Promise.all([polling, resetting]);
    assert.deepEqual(["queued", "preparing", "ready"].map(key => app.node("stat-" + key).textContent), ["0", "0", "0"]);
    assert.equal(app.document.querySelector(".marker.selected").dataset.restaurant, "r-actual");
    assert.equal(app.timers.size, 1);
});

for (const role of ["customer", "restaurant", "courier", "operator"]) {
    test("login handles the real " + role + " response and password visibility", async function () {
        const app = setup("login", role); await app.start();
        app.node("identifier").value = "entered@example.com";
        app.node("password").value = "test-only";
        await app.node("toggle").fire("click"); assert.equal(app.node("password").type, "text");
        await app.node("toggle").fire("click"); assert.equal(app.node("password").type, "password");
        await app.node("login-form").fire("submit");
        assert.equal(app.requests[0].body.get("identifier"), "entered@example.com");
        assert.equal(app.requests[0].body.get("password"), "test-only");
        assert.equal(app.navigations[0], { customer: "restaurants.html", restaurant: "restaurant-orders.html", courier: "courier.html", operator: "operator.html" }[role]);
        assert.equal(app.node("error").hidden, true);
    });
}

test("invalid login and duplicate submissions do not navigate or show success", async function () {
    const app = setup("login"); await app.start();
    let release;
    app.answer("/api/login", new Promise(function (resolve) { release = resolve; }));
    const first = app.node("login-form").fire("submit");
    assert.equal(app.node("login-form").querySelector('button[type="submit"]').disabled, true);
    await app.node("login-form").fire("submit");
    assert.equal(app.requests.length, 1);
    release({ ok: false, errors: [{ message: "Invalid credentials <b>" }] }); await first;
    assert.equal(app.node("error").textContent, "Invalid credentials <b>");
    assert.equal(app.navigations.length, 0); assert.equal(app.node("login-success").hidden, true);
    assert.equal(app.node("login-form").querySelector('button[type="submit"]').disabled, false);
});

test("session is loaded before protected data; expired and wrong-role sessions cannot render data", async function () {
    const app = setup("restaurants"); app.answer("/api/session", { ok: false }, 401); await app.start();
    assert.deepEqual(app.navigations, ["login.html"]); assert.equal(app.requests.length, 1);
    assert.equal(app.document.querySelectorAll(".restaurant-card").length, 0);
    const wrong = setup("restaurants", "restaurant"); await wrong.start();
    assert.deepEqual(wrong.navigations, ["restaurant-orders.html"]); assert.equal(wrong.requests.length, 1);
});

test("real logout waits for confirmation, handles failure and prevents duplicates", async function () {
    const app = setup("restaurants"); await app.start();
    assert.equal(app.requests[0].path, "/api/session");
    assert.equal(app.document.querySelector(".user-info span").textContent, "customer@example.com");
    app.answer("/api/logout", { ok: false, errors: [{ message: "Try again" }] }, 500);
    await app.document.querySelector(".logout-link").fire("click"); assert.equal(app.navigations.length, 0);
    await app.document.querySelector(".logout-link").fire("click"); assert.deepEqual(app.navigations, ["login.html"]);
    assert.equal(app.requests.at(-1).path, "/api/logout"); assert.equal(app.requests.at(-1).options.method, "POST");
});

test("registration preserves fields and role selection, shows confirmed success without creating a session", async function () {
    const app = setup("register"); await app.start();
    app.node("role").value = "restaurant"; await app.node("role").fire("change");
    assert.equal(app.node("restaurant-field").hidden, false);
    app.node("email").value = "new@example.com";
    await app.node("register-form").fire("submit");
    assert.equal(app.requests[0].path, "/api/register"); assert.equal(app.requests[0].body.get("email"), "new@example.com");
    assert.equal(app.node("register-success").hidden, false); assert.equal(app.navigations.length, 0);
    assert.equal(app.node("register-success").querySelector("a").href, "login.html");
    assert.equal(app.node("role").querySelectorAll("option").some(function (option) { return option.value === "operator"; }), false);
    app.answer("/api/register", { ok: false, errors: [{ message: "Email is already registered" }] });
    await app.node("register-form").fire("submit"); assert.match(app.node("error").textContent, /already registered/);
});

test("restaurant cards use only returned names, safe text, encoded links and neutral fallback branding", async function () {
    const app = setup("restaurants");
    app.answer("/api/restaurants", { ok: true, restaurants: [{ name: "<Cafe & Co>", status: "open" }] }); await app.start();
    const cards = app.document.querySelectorAll(".restaurant-card"); assert.equal(cards.length, 1);
    assert.equal(cards[0].querySelector("h3").textContent, "<Cafe & Co>");
    assert.equal(cards[0].querySelector("a").href, "menus.html?restaurant-name=%3CCafe%20%26%20Co%3E");
    assert.equal(cards[0].querySelectorAll("img").length, 0);
});

test("menu uses actual names/prices/status, blocks sold-out quantities, negative quantities and empty orders", async function () {
    const app = setup("menus"); await app.start();
    assert.equal(app.node("restaurant-name").textContent, "Actual Cafe");
    const cards = app.document.querySelectorAll(".menu-item"); assert.equal(cards.length, 3);
    assert.equal(cards[0].querySelector(".menu-item-name").textContent, "<b>Fresh side</b>");
    assert.equal(cards[0].querySelector(".menu-item-price").textContent, "$12.99");
    assert.equal(cards[2].querySelector("button").disabled, true);
    await cards[2].querySelectorAll("button")[1].fire("click"); assert.equal(cards[2].querySelector(".qty").textContent, "0");
    await cards[0].querySelector("button").fire("click"); assert.equal(cards[0].querySelector(".qty").textContent, "0");
    await app.node("order-form").fire("submit"); assert.equal(app.requests.some(function (request) { return request.path === "/api/orders"; }), false);
});

test("placement preserves paired repeated fields without identity or price, and logs real IDs", async function () {
    const app = setup("menus"); await app.start();
    const cards = app.document.querySelectorAll(".menu-item");
    await cards[0].querySelectorAll("button")[1].fire("click");
    await cards[0].querySelectorAll("button")[1].fire("click");
    await cards[1].querySelectorAll("button")[1].fire("click");
    await app.node("order-form").fire("submit");
    const body = app.requests.at(-1).body;
    assert.deepEqual(body.getAll("item-name"), ["<b>Fresh side</b>", "Drink"]);
    assert.deepEqual(body.getAll("quantity"), ["2", "1"]);
    assert.deepEqual([...new Set(body.keys())], ["restaurant-name", "item-name", "quantity"]);
    assert.equal(app.logs.filter(function (entry) { return entry[0] === "Success"; })[0][3].eventId, "stored-event");
    assert.match(app.node("page-message").textContent, /Order #42.*placed.*stored-event/);
    assert.equal(cards[0].querySelector(".qty").textContent, "0"); assert.equal(app.node("view-orders").hidden, false);
});

test("placement failures retain quantities, log errors and prevent duplicate requests", async function () {
    const app = setup("menus"); await app.start();
    const plus = app.document.querySelector(".menu-item").querySelectorAll("button")[1]; await plus.fire("click");
    let release; app.answer("/api/orders", new Promise(function (resolve) { release = resolve; }));
    const pending = app.node("order-form").fire("submit"); await app.node("order-form").fire("submit");
    assert.equal(app.requests.filter(function (request) { return request.path === "/api/orders"; }).length, 1);
    release({ ok: false, errors: [{ message: "Sold out now" }] }); await pending;
    assert.equal(app.document.querySelector(".qty").textContent, "1");
    assert.equal(app.logs.some(function (entry) { return entry[0] === "Success"; }), false);
    assert.match(app.node("page-message").textContent, /Sold out now/);
    assert.equal(plus.disabled, false);
});

test("missing restaurant, unavailable menu and empty datasets show readable states", async function () {
    const missing = setup("menus", "customer", ""); await missing.start();
    assert.match(missing.node("page-message").textContent, /Select a restaurant/); assert.equal(missing.requests.length, 1);
    for (const page of ["restaurants", "menus", "my-orders", "restaurant-orders", "restaurant-menu"]) {
        const app = setup(page, page.startsWith("restaurant-") ? "restaurant" : "customer");
        app.state.menu.items = [];
        app.answer("/api/restaurants", { ok: true, restaurants: [] }); await app.start();
        assert.equal(app.document.querySelectorAll(".order-card").length, 0);
        if (page === "restaurants") assert.match(app.node("page-message").textContent, /no open restaurants/);
        if (page === "menus") assert.match(app.node("page-message").textContent, /no menu items/);
        if (page === "my-orders") assert.equal(app.node("empty-orders").hidden, false);
        if (page === "restaurant-menu") assert.equal(app.node("empty-menu").hidden, false);
    }
    const closed = setup("menus"); closed.state.menu.restaurant.status = "closed"; await closed.start();
    assert.equal(closed.node("order-form").querySelector('button[type="submit"]').disabled, true);
    assert.equal(closed.document.querySelector(".stepper button").disabled, true);
});

test("My Orders renders only returned data and cancels the actual PLACED order ID", async function () {
    const app = setup("my-orders"); app.state.orders = [order(81, "placed"), order(82, "ready"), order(83, "rejected")];
    await app.start(); assert.equal(app.document.querySelectorAll(".order-card").length, 3);
    assert.equal(app.document.querySelector(".order-id").textContent, "Order #81 - Actual Cafe");
    assert.equal(app.document.querySelectorAll(".cancel-btn[data-order-id]").length, 1);
    assert.equal(app.document.querySelectorAll(".order-card")[2].querySelectorAll(".order-lines")[1].textContent, "Reason: <img src=x>");
    app.answer("/api/orders/cancel", { ok: true, orderId: "81", state: "cancelled", eventId: "cancel-event" });
    app.state.orders[0] = order(81, "cancelled");
    await app.document.querySelector("button[data-order-id]").fire("click");
    const cancel = app.requests.find(function (request) { return request.path === "/api/orders/cancel"; });
    assert.equal(cancel.body.toString(), "order-id=81");
    assert.equal(app.document.querySelectorAll("button[data-order-id]").length, 0);
    assert.equal(app.logs.find(function (entry) { return entry[0] === "Success"; })[3].eventId, "cancel-event");
});

test("history refunds the selected delivered order and renders the refreshed ledger", async function () {
    const app = setup("history", "operator");
    const delivered = { ...order(81, "delivered"), totalCents: 1348 };
    const summary = { ok: true, summary: { ...delivered, subtotalCents: 499, deliveryFeeCents: 399,
        serviceFeeCents: 200, surchargeCents: 250, lines: [{ itemName: "Fries", quantity: 1, totalCents: 499 }] } };
    app.answer("/api/history", { ok: true, orders: [delivered], ledger: [] });
    app.answer("/api/history/summary", summary);
    await app.start();

    const button = app.node("refund-btn");
    assert.equal(button.hidden, false);
    assert.equal(app.node("summary-refund").hidden, true);
    let release;
    app.answer("/api/orders/refund", new Promise(function (resolve) { release = resolve; }));
    app.answer("/api/history", { ok: true, orders: [{ ...delivered, state: "refunded" }],
        ledger: [{ entryId: "L-2", orderId: "81", type: "refund", state: "refunded", totalCents: -1348, times: [] }] });
    app.answer("/api/history/summary", summary);
    const pending = button.fire("click");
    await settle();
    assert.equal(button.disabled, true);
    await button.fire("click");
    const refunds = app.requests.filter(function (request) { return request.path === "/api/orders/refund"; });
    assert.deepEqual(refunds.map(function (request) { return request.body.toString(); }), ["order-id=81"]);
    release({ ok: true, orderId: "81", state: "refunded", eventId: "refund-event" });
    await pending;
    assert.equal(button.hidden, true);
    assert.equal(app.node("summary-state").textContent, "refunded");
    assert.equal(app.node("summary-refund").hidden, false);
    assert.equal(app.node("summary-refund-amount").textContent, "-$13.48");
    assert.match(app.node("ledger-rows").textContent, /refund.*-\$13\.48/);

    const customer = setup("history", "customer");
    customer.answer("/api/history", { ok: true, orders: [delivered], ledger: [] });
    customer.answer("/api/history/summary", summary);
    await customer.start();
    assert.equal(customer.node("refund-btn").hidden, true);
});

test("My Orders shows readable loading text while awaiting the backend", async function () {
    const app = setup("my-orders");
    let release;
    app.answer("/api/orders/mine", new Promise(function (resolve) { release = resolve; }));
    const pending = app.start();
    await settle();
    assert.equal(app.node("page-message").textContent, "Loading orders...");
    release({ ok: true, orders: [] });
    await pending;
    assert.equal(app.node("page-message").textContent, "");
});

test("dashboard refresh keeps the newest authoritative order response when reads overlap", async function () {
    const app = setup("my-orders");
    app.state.orders = [order(1, "placed")];
    await app.start();
    let releaseFirst;
    app.answer("/api/orders/mine", new Promise(function (resolve) { releaseFirst = resolve; }));
    const first = app.dashboard.refresh(["orders"]);
    await settle();
    app.state.orders = [order(2, "ready")];
    await app.dashboard.refresh(["orders"]);
    releaseFirst({ ok: true, orders: [order(1, "placed")] });
    await first;
    assert.match(app.document.querySelector(".order-id").textContent, /#2/);
    assert.equal(app.document.querySelector(".badge").textContent, "ready");
});

test("a successful command keeps its success result when a dashboard reader fails", async function () {
    const app = setup("my-orders");
    await app.start();
    app.dashboard.registerRefresh("orders", async function () { throw new Error("Orders refresh unavailable"); });
    const result = await app.page.command("CANCEL_ORDER", "/api/orders/cancel", { "order-id": "1" }, "Order cancelled");
    assert.equal(result.state, "placed");
    assert.equal(app.logs.some(function (entry) { return entry[0] === "Success" && entry[1] === "CANCEL_ORDER"; }), true);
    assert.equal(app.logs.some(function (entry) { return entry[0] === "Error" && entry[1] === "DASH_REFRESH"; }), true);
});

test("restaurant board uses real states and counts without inventing queue positions or times", async function () {
    const app = setup("restaurant-orders", "restaurant");
    app.state.orders = [order(1, "placed"), order(2, "accepted"), order(3, "preparing"), order(4, "ready"), order(5, "rejected"), order(6, "cancelled")];
    await app.start();
    assert.equal(app.node("restaurant-name").textContent, "Actual Cafe");
    assert.deepEqual(app.document.querySelectorAll(".count").map(function (node) { return node.textContent; }), ["1", "1", "1", "1"]);
    assert.equal(app.node("terminal-orders").querySelectorAll(".order-card").length, 2);
    assert.equal(app.document.querySelectorAll(".queue-position, .order-time").length, 0);
    assert.equal(app.requests.some(function (request) { return request.path === "/api/orders/restaurant"; }), true);
});

for (const [action, state] of [["accept", "placed"], ["reject", "placed"], ["prepare", "accepted"], ["ready", "preparing"]]) {
    test("restaurant " + action + " calls the matching endpoint with real ID and refreshes", async function () {
        const app = setup("restaurant-orders", "restaurant"); app.state.orders = [order(9, state)]; await app.start();
        const button = app.document.querySelector('button[data-action="' + action + '"]');
        if (action === "reject") {
            await button.fire("click"); assert.equal(app.requests.some(function (request) { return request.path === "/api/orders/reject"; }), false);
            button.closest(".order-card").querySelector("textarea").value = "No stock";
        }
        app.answer("/api/orders/" + action, { ok: true, orderId: "9", state: "ready", eventId: "transition-event" });
        await button.fire("click");
        const request = app.requests.find(function (request) { return request.path === "/api/orders/" + action; });
        assert.equal(request.body.get("order-id"), "9");
        if (action === "reject") assert.equal(request.body.get("reason"), "No stock");
        assert.equal(app.requests.at(-1).path, "/api/orders/restaurant");
        assert.equal(app.logs.find(function (entry) { return entry[0] === "Success"; })[3].eventId, "transition-event");
    });
}

test("queue errors preserve the confirmed board state and log no false success", async function () {
    const app = setup("restaurant-orders", "restaurant"); app.state.orders = [order(10, "accepted")]; await app.start();
    app.answer("/api/orders/prepare", { ok: false, errors: [{ message: "Prepare the queue head first" }] });
    await app.document.querySelector('button[data-action="prepare"]').fire("click");
    assert.equal(app.document.querySelector('[data-state="accepted"] .count').textContent, "1");
    assert.match(app.node("page-message").textContent, /queue head/); assert.equal(app.logs.some(function (entry) { return entry[0] === "Success"; }), false);
});

test("restaurant pause changes status only after success and never offers reopening", async function () {
    const app = setup("restaurant-orders", "restaurant"); app.state.orders = [order(2, "accepted")]; await app.start();
    app.answer("/api/restaurants/pause", { ok: false, errors: [{ message: "Pause refused" }] });
    await app.node("pause-btn").fire("click"); assert.equal(app.node("status-badge").textContent, "open");
    app.answer("/api/restaurants/pause", { ok: true, restaurant: { name: "Actual Cafe", status: "paused" } });
    await app.node("pause-btn").fire("click");
    assert.equal(app.node("status-badge").textContent, "paused"); assert.equal(app.node("pause-btn").hidden, true);
    assert.equal(app.node("pause-banner").hidden, false); assert.match(app.node("pause-banner").textContent, /operator/);
    assert.equal(app.document.querySelector('button[data-action="prepare"]').disabled, false);
    assert.equal(app.requests.some(function (request) { return request.path.includes("reopen"); }), false);
});

test("menu changes preserve item IDs, convert exact cents and use status-only and update APIs", async function () {
    const app = setup("restaurant-menu", "restaurant"); await app.start();
    const rows = app.document.querySelectorAll(".menu-edit-row");
    assert.equal(rows[0].querySelector("input").value, "<b>Fresh side</b>");
    rows[0].querySelectorAll("input")[1].value = "0.29";
    rows[1].querySelector("select").value = "sold_out";
    app.answer("/api/menus/update", { ok: true, item: { ...menu().items[0], priceCents: 29 } });
    app.answer("/api/menus/status", { ok: true, item: { ...menu().items[1], status: "sold_out" } });
    await app.node("menu-form").fire("submit");
    const update = app.requests.find(function (request) { return request.path === "/api/menus/update"; });
    const status = app.requests.find(function (request) { return request.path === "/api/menus/status"; });
    assert.equal(update.body.get("item-id"), "side"); assert.equal(update.body.get("price-cents"), "29");
    assert.equal(update.body.get("restaurant-name"), "Actual Cafe"); assert.equal(status.body.get("item-id"), "drink");
});

test("menu rejects invalid prices and adds only supported fields with exact dollar conversion", async function () {
    const app = setup("restaurant-menu", "restaurant"); await app.start();
    for (const price of ["-1", "1.999", "NaN", "1e2", "", "9999999999"]) {
        app.node("new-price").value = price; await app.node("add-item-form").fire("submit");
    }
    assert.equal(app.requests.some(function (request) { return request.path === "/api/menus/add"; }), false);
    app.node("new-price").value = "12.99"; app.node("new-name").value = "New item";
    app.answer("/api/menus/add", { ok: true, item: { id: "new", name: "New item", priceCents: 1299, status: "available" } });
    await app.node("add-item-form").fire("submit");
    const request = app.requests.find(function (request) { return request.path === "/api/menus/add"; });
    assert.equal(request.body.get("price-cents"), "1299");
    assert.deepEqual([...request.body.keys()], ["restaurant-name", "name", "price-cents"]);
    assert.equal(app.document.querySelectorAll("#new-category, #new-ingredients, .tag-options").length, 0);
});

test("a partial menu save reports confirmed items without falsely claiming all edits succeeded", async function () {
    const app = setup("restaurant-menu", "restaurant"); await app.start();
    for (const row of app.document.querySelectorAll(".menu-edit-row").slice(0, 2)) row.querySelector("select").value = "sold_out";
    app.answer("/api/menus/status", { ok: true, item: { ...menu().items[0], status: "sold_out" } });
    app.answer("/api/menus/status", { ok: false, errors: [{ message: "Menu changed elsewhere" }] });
    await app.node("menu-form").fire("submit");
    assert.match(app.node("page-message").textContent, /1 item\(s\) saved.*Menu changed elsewhere/);
    assert.equal(app.logs.filter(function (entry) { return entry[0] === "Success"; }).length, 1);
});

test("protected request expiry redirects to login and incomplete successes cannot log fake IDs", async function () {
    const app = setup("menus"); await app.start();
    await app.document.querySelector(".menu-item").querySelectorAll("button")[1].fire("click");
    app.answer("/api/orders", { ok: true }); await app.node("order-form").fire("submit");
    assert.equal(app.logs.some(function (entry) { return entry[0] === "Success"; }), false);
    assert.doesNotMatch(app.node("page-message").textContent, /undefined|null/);
    app.answer("/api/orders", "malformed", 401); await app.node("order-form").fire("submit");
    assert.deepEqual(app.navigations, ["login.html"]);
});

for (const operation of ["register", "logout", "cancel", "accept", "update", "add"]) {
    test(operation + " ignores a second submission while the real request is pending", async function () {
        const page = operation === "register" ? "register" : operation === "logout" ? "restaurants"
            : operation === "cancel" ? "my-orders" : operation === "accept" ? "restaurant-orders" : "restaurant-menu";
        const app = setup(page, ["restaurant-orders", "restaurant-menu"].includes(page) ? "restaurant" : "customer");
        app.state.orders = [order(77, "placed")]; await app.start();
        let node;
        let route;
        let result = { ok: true };
        let event = "submit";
        if (operation === "register") { node = app.node("register-form"); route = "/api/register"; }
        else if (operation === "logout") { node = app.document.querySelector(".logout-link"); route = "/api/logout"; event = "click"; }
        else if (operation === "cancel" || operation === "accept") {
            node = app.document.querySelector(operation === "cancel" ? "button[data-order-id]" : 'button[data-action="accept"]');
            route = "/api/orders/" + operation; event = "click";
            result = { ok: true, orderId: "77", state: operation === "cancel" ? "cancelled" : "accepted", eventId: "stored-event" };
        } else {
            route = "/api/menus/" + operation;
            result = { ok: true, item: menu().items[0] };
            if (operation === "update") {
                app.document.querySelector(".menu-edit-row input").value = "Updated name";
                node = app.node("menu-form");
            } else {
                app.node("new-name").value = "New side"; app.node("new-price").value = "1.00";
                node = app.node("add-item-form");
            }
        }
        let release; app.answer(route, new Promise(function (resolve) { release = resolve; }));
        const pending = node.fire(event);
        await node.fire(event);
        assert.equal(app.requests.filter(function (request) { return request.path === route; }).length, 1);
        release(result); await pending;
    });
}

// Opt-in because this changes the disposable in-memory data of an actual local server.
// GITHUNGRY_TEST_URL=http://localhost:8080 node --test test/ui/frontend-integration.test.js
test("real Java server: page scripts complete customer, restaurant, courier, operator, map and history workflows", {
    skip: !process.env.GITHUNGRY_TEST_URL, timeout: 60000
}, async function () {
    const base = new URL(process.env.GITHUNGRY_TEST_URL);
    assert.ok(["localhost", "127.0.0.1", "[::1]"].includes(base.hostname), "only test a local disposable server");
    // A test-only cookie jar emulates the browser. Production scripts never access the cookie.
    let cookie = "";
    const transport = async function (path, options) {
        const headers = new Headers(options.headers);
        if (cookie) headers.set("Cookie", cookie);
        const response = await fetch(new URL(path, base), { ...options, headers });
        const received = response.headers.get("set-cookie");
        if (received) cookie = received.split(";", 1)[0];
        return response;
    };
    const config = Object.fromEntries(fs.readFileSync(new URL("../../technical-services/config/seed.properties", import.meta.url), "utf8")
        .split(/\r?\n/).filter(function (line) { return line.includes("="); }).map(function (line) {
            const at = line.indexOf("="); return [line.slice(0, at), line.slice(at + 1)];
        }));
    async function start(page, role = "customer", search = "") {
        const app = setup(page, role, search, transport); await app.start(); return app;
    }
    async function login(role, position = 0) {
        const app = await start("login", role);
        const key = Object.keys(config).filter(function (key) { return key.endsWith(".role") && config[key].toLowerCase() === role; })[position].replace(/role$/, "");
        app.node("identifier").value = config[key + "email"];
        app.node("password").value = config[key + "password"];
        await app.node("login-form").fire("submit");
        assert.equal(app.node("error").hidden, true, "real seeded login succeeds");
        return app;
    }
    async function logout(app) { await app.document.querySelector(".logout-link").fire("click"); assert.equal(app.navigations.at(-1), "login.html"); }
    await login("operator");
    const initialOperator = await start("operator", "operator");
    await initialOperator.node("reset-btn").fire("click");
    await logout(initialOperator);
    const invalid = await start("login");
    invalid.node("identifier").value = "invalid@example.com";
    invalid.node("password").value = "invalid-test-password";
    await invalid.node("login-form").fire("submit");
    assert.match(invalid.node("error").textContent, /Invalid email or password/);
    assert.equal(invalid.navigations.length, 0);
    await login("customer");
    const liveMap = await start("map", "customer", "");
    const courierMarkers = liveMap.document.querySelectorAll(".marker-courier");
    assert.deepEqual(courierMarkers.map(function (marker) { return marker.dataset.courier; }),
        ["courier@demo.example", "courier.two@demo.example"]);
    assert.match(courierMarkers[0].title, /45\.4958, -73\.5792/);
    const restaurants = await start("restaurants");
    const link = restaurants.document.querySelector(".restaurant-card a");
    assert.ok(link.href.includes("restaurant-name=Boustan"));
    const customerMenu = await start("menus", "customer", "?restaurant-name=Boustan");
    assert.equal(customerMenu.document.querySelectorAll(".menu-item").length, 3);
    assert.equal(customerMenu.document.querySelector(".sold-out button").disabled, true);
    async function place() {
        const fries = customerMenu.document.querySelectorAll(".menu-item").find(function (card) { return card.querySelector(".menu-item-name").textContent === "Fries"; });
        assert.equal(fries.querySelector(".menu-item-price").textContent, "$4.99");
        await fries.querySelectorAll("button")[1].fire("click");
        await customerMenu.node("order-form").fire("submit");
        const success = customerMenu.logs.filter(function (entry) { return entry[0] === "Success"; }).at(-1);
        assert.ok(success, customerMenu.node("page-message").textContent);
        assert.match(success[3].eventId, /^[0-9a-f-]{36}$/);
        return success[3].orderId;
    }
    const first = await place();
    const second = await place();
    const cancelId = await place();
    const rejectedId = await place();
    let mine = await start("my-orders");
    const cancel = mine.document.querySelectorAll("button[data-order-id]").find(function (button) { return button.dataset.orderId === cancelId; });
    assert.ok(cancel);
    await cancel.fire("click");
    assert.equal(mine.document.querySelectorAll("button[data-order-id]").some(function (button) { return button.dataset.orderId === cancelId; }), false);
    await logout(mine);
    await login("restaurant");
    const board = await start("restaurant-orders", "restaurant");
    async function action(name, id) {
        const button = board.document.querySelectorAll('button[data-action="' + name + '"]').find(function (button) { return button.dataset.orderId === id; });
        assert.ok(button, "actual backend order offers " + name);
        if (name === "reject") button.closest(".order-card").querySelector("textarea").value = "No stock in smoke test";
        await button.fire("click");
    }
    await action("accept", second);
    await action("accept", first);
    await action("prepare", first);
    assert.match(board.node("page-message").textContent, /queue|first|FIFO/i);
    await action("prepare", second);
    await action("ready", second);
    await action("prepare", first);
    await action("ready", first);
    await action("reject", rejectedId);
    assert.ok(board.logs.filter(function (entry) { return entry[0] === "Success"; }).every(function (entry) { return entry[3].eventId; }));
    await logout(board);
    await login("customer");
    mine = await start("my-orders");
    assert.ok(mine.document.querySelectorAll(".order-card").some(function (card) {
        return card.querySelector(".order-id").textContent.includes("#" + first + " ") && card.querySelector(".badge").textContent === "ready";
    }));
    await logout(mine);
    await login("restaurant");
    const staffMenu = await start("restaurant-menu", "restaurant");
    let friesRow = staffMenu.document.querySelectorAll(".menu-edit-row").find(function (row) { return row.querySelector("input").value === "Fries"; });
    friesRow.querySelector("select").value = "sold_out";
    await staffMenu.node("menu-form").fire("submit");
    friesRow = staffMenu.document.querySelectorAll(".menu-edit-row").find(function (row) { return row.querySelector("input").value === "Fries"; });
    assert.equal(friesRow.querySelector("select").value, "sold_out");
    friesRow.querySelectorAll("input")[1].value = "12.99";
    await staffMenu.node("menu-form").fire("submit");
    assert.ok(staffMenu.document.querySelectorAll(".menu-edit-row").some(function (row) {
        return row.querySelector("input").value === "Fries" && row.querySelectorAll("input")[1].value === "12.99";
    }));
    staffMenu.node("new-name").value = "Integration side";
    staffMenu.node("new-price").value = "0.29";
    await staffMenu.node("add-item-form").fire("submit");
    assert.ok(staffMenu.document.querySelectorAll(".menu-edit-row").some(function (row) { return row.querySelector("input").value === "Integration side"; }));
    const pauseBoard = await start("restaurant-orders", "restaurant");
    const count = pauseBoard.document.querySelectorAll(".order-card").length;
    await pauseBoard.node("pause-btn").fire("click");
    assert.equal(pauseBoard.node("status-badge").textContent, "paused");
    assert.equal(pauseBoard.node("pause-btn").hidden, true);
    assert.equal(pauseBoard.document.querySelectorAll(".order-card").length, count);
    await logout(pauseBoard);
    const expired = await start("restaurants");
    assert.deepEqual(expired.navigations, ["login.html"]);

    await login("courier");
    const courier = await start("courier", "courier", "?view=offline&order-id=999");
    assert.equal(courier.node("courier-app").dataset.view, "offered");
    await courier.node("go-off-duty").fire("click");
    assert.equal(courier.node("state-badge").textContent, "offline");
    await courier.node("go-on-duty").fire("click");
    assert.equal(courier.node("courier-app").dataset.view, "offered");
    await courier.node("decline-offer").fire("click");
    assert.equal(courier.node("state-badge").textContent, "offline");
    await courier.node("go-on-duty").fire("click");
    const deliveryId = courier.node("order-id").textContent.slice(1);
    assert.notEqual(deliveryId, "999");
    await courier.node("accept-offer").fire("click");
    assert.equal(courier.node("state-badge").textContent, "assigned");
    await courier.node("confirm-pickup").fire("click");
    assert.equal(courier.node("state-badge").textContent, "carrying");
    assert.equal(courier.node("order-badge").textContent, "picked up");
    await courier.node("confirm-delivery").fire("click");
    assert.equal(courier.node("state-badge").textContent, "idle");
    assert.equal(courier.node("order-id").textContent, "-");
    const courierHistory = await start("history", "courier");
    assert.match(courierHistory.node("history-rows").textContent, new RegExp("#" + deliveryId));
    assert.doesNotMatch(courierHistory.node("history-rows").textContent, /\$/);
    await logout(courier);
    // The other seeded courier accepts the remaining READY order, then independently goes offline.
    await login("courier", 1);
    const assignedCourier = await start("courier", "courier");
    const reassignedId = assignedCourier.node("order-id").textContent.slice(1);
    await assignedCourier.node("accept-offer").fire("click");
    assert.equal(assignedCourier.node("state-badge").textContent, "assigned");
    const oldCourierId = (await assignedCourier.api.get("/api/session")).session.email;
    await assignedCourier.node("go-off-duty").fire("click");
    assert.equal(assignedCourier.node("state-badge").textContent, "offline");
    assert.equal(assignedCourier.node("order-id").textContent, "#" + reassignedId);
    await logout(assignedCourier);
    await login("operator");
    const operator = await start("operator", "operator");
    const reassign = operator.node("stalled-rows").querySelector('button[data-order-id="' + reassignedId + '"]');
    assert.ok(reassign && !reassign.disabled, "real stalled READY assignment is eligible for reassignment");
    await reassign.fire("click");
    const reassignedMap = await operator.api.get("/api/map");
    assert.equal(reassignedMap.couriers.find(value => value.courierId === oldCourierId).deliveryState, "OFFLINE");
    assert.equal(reassignedMap.couriers.find(value => value.courierId === oldCourierId).assignedOrderId, null);
    assert.equal(reassignedMap.couriers.some(value => String(value.assignedOrderId) === reassignedId), false,
        "the reassigned order is offered, not assigned");
    assert.equal(reassignedMap.dispatchQueue.some(value => value.orderId === reassignedId), false,
        "the reassigned order is offered to the idle courier instead of queued");
    assert.equal(operator.node("stalled-rows").querySelector('button[data-order-id="' + reassignedId + '"]'), null,
        "a new offer is not shown as an accepted assignment");
    assert.equal(operator.logs.some(entry => entry[0] === "Success" && entry[1] === "REASSIGN_ORDER"), true);
    const reopen = operator.document.querySelectorAll('button[data-action="reopen"]').find(button => button.dataset.restaurant === "Boustan");
    assert.ok(reopen); await reopen.fire("click");
    assert.match(operator.node("restaurant-rows").textContent, /Boustan/);
    const history = await start("history", "operator");
    assert.match(history.node("ledger-rows").textContent, /L-1/);
    assert.equal(history.node("summary-section").hidden, false);
    assert.equal(history.node("refund-btn").disabled, false);
    await history.node("refund-btn").fire("click");
    assert.equal(history.node("summary-state").textContent, "refunded");
    assert.equal(history.node("refund-btn").hidden, true);
    const refundedHistory = await history.api.get("/api/history");
    const financialEntries = refundedHistory.ledger.filter(entry => entry.orderId === deliveryId);
    assert.equal(financialEntries.filter(entry => entry.type === "charge").length, 1);
    assert.equal(financialEntries.filter(entry => entry.type === "refund").length, 1);
    assert.equal(financialEntries.find(entry => entry.type === "refund").totalCents,
        -financialEntries.find(entry => entry.type === "charge").totalCents);
    const map = await start("map", "operator");
    const suppliedMap = await map.api.get("/api/map");
    assert.equal(map.document.querySelectorAll(".marker[data-restaurant]").length,
        suppliedMap.restaurants.filter(value => Number.isFinite(value.latitude) && Number.isFinite(value.longitude)).length);
    await map.document.querySelector(".marker[data-restaurant]").fire("click");
    assert.notEqual(map.node("info-restaurant").textContent, "None selected");
    const selectedCounts = suppliedMap.orderCounts.find(entry => entry.restaurantId === map.document.querySelector(".marker.selected").dataset.restaurant);
    for (const key of ["queued", "preparing", "ready"]) assert.equal(map.node("stat-" + key).textContent, String(selectedCounts[key]));
    await operator.node("reset-btn").fire("click");
    assert.equal(operator.node("stalled-rows").children.length, 0);
    await history.dashboard.refresh(["history"]);
    assert.equal(history.node("history-rows").children.length, 0);
    assert.equal(history.node("ledger-rows").children.length, 0);
    assert.equal(history.node("summary-section").hidden, true);
    await map.dashboard.refresh(["map"]);
    assert.equal(map.node("stat-queued").textContent, "0");
    assert.equal(map.node("stat-preparing").textContent, "0");
    assert.equal(map.node("stat-ready").textContent, "0");
    await logout(operator); await login("courier");
    const resetCourier = await start("courier", "courier");
    assert.equal(resetCourier.node("state-badge").textContent, "idle");
    assert.equal(resetCourier.node("order-id").textContent, "-");
});

// Phase III integration fixtures contain backend-shaped values, never page-owned preview state.
function courierOrder(state = "ready") {
    return { orderId: "77", restaurantName: "Real Kitchen <b>", state, customerId: "actual@example.com", lines: [{ itemName: "Real item <img>", quantity: 2 }] };
}
function courierData(state, offer = null, assignment = null) {
    return { ok: true, courierState: state, dutyStatus: state === "offline" ? "OFF_DUTY" : "ON_DUTY", offer, assignment };
}
function mapData(status = "OPEN") {
    return { ok: true, restaurants: [{ restaurantId: "r-actual", name: "Real Kitchen <b>", status, latitude: 45.5, longitude: -73.5 }],
        couriers: [], dispatchQueue: [{ orderId: "77", restaurantId: "r-actual", queueStatus: "QUEUED", assignedCourierId: null, queuePosition: 2 }],
        orderCounts: [{ restaurantId: "r-actual", queued: 2, preparing: 1, ready: 3 }] };
}
function summary(id) {
    return { ok: true, summary: { orderId: String(id), restaurantName: "Real Kitchen", lines: [{ itemName: "Real item", quantity: 1, totalCents: 1000 }],
        subtotalCents: 1000, deliveryFeeCents: 100, serviceFeeCents: 100, surchargeCents: 34, totalCents: 1234 } };
}

for (const [page, role, home] of [["courier", "operator", "operator.html"], ["operator", "courier", "courier.html"]]) {
    test("wrong-role " + page + " page redirects to the real role home", async function () {
        const app = setup(page, role); await app.start();
        assert.deepEqual(app.navigations, [home]);
        assert.equal(app.requests.length, 1);
    });
}

test("courier ignores preview identity/state and displays only the server dashboard", async function () {
    const app = setup("courier", "courier", "?view=carrying&ready=1&courierId=other&order-id=999");
    await app.start();
    assert.equal(app.node("courier-app").dataset.view, "idle");
    assert.equal(app.node("state-badge").textContent, "idle");
    assert.equal(app.node("order-id").textContent, "-");
    assert.equal(app.requests.at(-1).path, "/api/courier/dashboard");
    assert.equal(app.node("confirm-delivery").disabled, true);
    assert.equal(app.node("confirm-pickup").disabled, true);
    assert.equal(app.node("order-customer").closest("div").hidden, true);
    assert.equal(app.timers.size, 1);
    assert.doesNotMatch(source("courier.html"), /Daniel Demo|2 x Shawarma|>Boustan</);
});

for (const [id, before, after, path] of [
    ["go-on-duty", courierData("offline"), courierData("idle"), "/api/courier/on-duty"],
    ["go-off-duty", courierData("idle"), courierData("offline"), "/api/courier/off-duty"],
    ["accept-offer", courierData("idle", courierOrder()), courierData("assigned", null, courierOrder()), "/api/orders/offer/accept"],
    ["decline-offer", courierData("idle", courierOrder()), courierData("offline"), "/api/orders/offer/decline"],
    ["confirm-pickup", courierData("assigned", null, courierOrder()), courierData("carrying", null, courierOrder("picked_up")), "/api/orders/pickup"],
    ["confirm-delivery", courierData("carrying", null, courierOrder("picked_up")), courierData("idle"), "/api/orders/delivery"]
]) {
    test("courier " + id + " sends one real command, prevents duplicates and refreshes", async function () {
        const app = setup("courier", "courier", "?order-id=999"); app.state.courier = before; await app.start();
        if (before.offer || before.assignment) {
            assert.equal(app.node("order-id").textContent, "#77");
            assert.equal(app.node("order-restaurant").textContent, "Real Kitchen <b>");
            assert.equal(app.node("order-items").textContent, "2 x Real item <img>");
        }
        let release; app.answer(path, new Promise(function (resolve) { release = resolve; }));
        app.state.courier = after;
        const first = app.node(id).fire("click"); await app.node(id).fire("click");
        const requests = app.requests.filter(function (request) { return request.path === path; });
        assert.equal(requests.length, 1);
        assert.equal(requests[0].body.get("order-id"), id.startsWith("confirm-") ? "77" : null);
        assert.equal(requests[0].body.has("courierId"), false);
        assert.equal(app.node(id).disabled, true);
        assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 0);
        release(path.startsWith("/api/courier/") ? { ok: true } : { ok: true, orderId: "77", state: "ready", eventId: "backend-event" });
        await first;
        assert.equal(app.node("state-badge").textContent, after.courierState);
        assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 1);
        assert.equal(app.requests.at(-1).path, "/api/courier/dashboard");
        if (id === "confirm-pickup") assert.equal(app.node("order-badge").textContent, "picked up");
        if (id === "confirm-delivery") assert.equal(app.node("order-id").textContent, "-");
    });
}

test("courier invalid buttons remain unavailable and refusal shows actual backend error", async function () {
    const app = setup("courier", "courier"); app.state.courier = courierData("assigned", null, courierOrder("preparing")); await app.start();
    assert.equal(app.node("go-off-duty").disabled, false);
    for (const id of ["go-on-duty", "accept-offer", "decline-offer", "confirm-pickup", "confirm-delivery"]) {
        assert.equal(app.node(id).disabled, true); await app.node(id).fire("click");
    }
    assert.equal(app.requests.filter(request => request.options.method === "POST").length, 0);
    app.state.courier = courierData("assigned", null, courierOrder()); await app.dashboard.refresh(["couriers"]);
    app.answer("/api/orders/pickup", { ok: false, errors: [{ message: "This order is not assigned to you." }] });
    await app.node("confirm-pickup").fire("click");
    assert.match(app.node("page-message").textContent, /not assigned to you/);
    assert.equal(app.node("state-badge").textContent, "assigned");
    assert.equal(app.logs.some(entry => entry[0] === "Success"), false);
});

test("courier slow poll cannot overwrite a command or overlap its replacement read", async function () {
    const app = setup("courier", "courier"); await app.start();
    let release; app.answer("/api/courier/dashboard", new Promise(resolve => { release = resolve; }));
    const polling = app.poll(); await settle();
    const reads = app.requests.filter(request => request.path === "/api/courier/dashboard").length;
    app.state.courier = courierData("offline");
    const command = app.node("go-off-duty").fire("click"); await settle();
    assert.equal(app.requests.filter(request => request.path === "/api/courier/dashboard").length, reads);
    release(courierData("idle")); await Promise.all([polling, command]);
    assert.equal(app.node("state-badge").textContent, "offline");
    assert.equal(app.timers.size, 1);
    assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 1);
    await app.poll(); assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 1);
});

test("courier polling stops on session expiry and page navigation ignores late data", async function () {
    const app = setup("courier", "courier"); await app.start();
    app.answer("/api/courier/dashboard", { ok: false, errors: [{ message: "Session expired" }] }, 401);
    await app.poll(); assert.deepEqual(app.navigations, ["login.html"]); assert.equal(app.timers.size, 0);
    const second = setup("courier", "courier"); await second.start();
    let release; second.answer("/api/courier/dashboard", new Promise(resolve => { release = resolve; }));
    const polling = second.poll(); await settle(); second.lifecycle("pagehide");
    release(courierData("carrying", null, courierOrder("picked_up"))); await polling;
    assert.equal(second.node("state-badge").textContent, "idle"); assert.equal(second.timers.size, 0);
});

test("operator uses real map rows and queue positions without offering reassignment for unassigned orders", async function () {
    const app = setup("operator", "operator"); app.answer("/api/map", mapData()); await app.start();
    assert.match(app.node("restaurant-rows").textContent, /Real Kitchen <b>/);
    assert.doesNotMatch(app.node("restaurant-rows").textContent, /Boustan|Bei|Amir/);
    assert.match(app.node("stalled-rows").textContent, /#77/);
    assert.match(app.node("stalled-rows").textContent, /Awaiting dispatch/);
    assert.equal(app.node("stalled-rows").querySelectorAll("button").length, 0);
    assert.equal(app.node("stalled-rows").children[0].children[4].textContent, "2");
    assert.equal(app.requests.some(request => request.path === "/api/restaurants"), false);
    assert.doesNotMatch(source("operator.html"), /8 min|3 min|Courier went offline/);
});

for (const [action, state, next] of [["pause", "OPEN", "PAUSED"], ["reopen", "PAUSED", "OPEN"]]) {
    test("operator " + action + " uses real restaurant name and refreshes after success", async function () {
        const app = setup("operator", "operator"); app.answer("/api/map", mapData(state)); await app.start();
        app.answer("/api/restaurants/" + action, { ok: true, restaurant: { name: "Real Kitchen <b>", status: next.toLowerCase() } });
        app.answer("/api/map", mapData(next));
        await app.document.querySelector('button[data-action="' + action + '"]').fire("click");
        assert.equal(app.requests.find(request => request.path === "/api/restaurants/" + action).body.get("restaurant-name"), "Real Kitchen <b>");
        assert.match(app.node("restaurant-rows").textContent, new RegExp(next.toLowerCase()));
        assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 1);
    });
}

test("operator errors never claim success and reset removes stale rows", async function () {
    const app = setup("operator", "operator"); app.answer("/api/map", mapData()); await app.start();
    app.answer("/api/restaurants/pause", { ok: false, errors: [{ message: "Operator action refused" }] }, 403);
    app.answer("/api/map", mapData()); await app.document.querySelector('button[data-action="pause"]').fire("click");
    assert.match(app.node("page-message").textContent, /refused/); assert.equal(app.logs.some(entry => entry[0] === "Success"), false);
    app.answer("/api/map", { ok: true, restaurants: [], couriers: [], dispatchQueue: [], orderCounts: [] });
    await app.node("reset-btn").fire("click");
    assert.match(app.node("restaurant-rows").textContent, /No restaurants/);
    assert.equal(app.node("stalled-rows").children.length, 0); assert.equal(app.node("stalled-empty").hidden, false);
});

test("map renders safe real restaurant details, preserves selection, replaces markers and toggles labels", async function () {
    const app = setup("map", "operator"); app.answer("/api/map", mapData()); await app.start();
    let marker = app.document.querySelector(".marker[data-restaurant]");
    assert.equal(marker.dataset.restaurant, "r-actual"); assert.equal(marker.style.left, "50%");
    await marker.fire("click"); assert.equal(app.node("info-restaurant").textContent, "Real Kitchen <b>");
    assert.match(app.node("restaurant-detail").textContent, /Dispatch position 2/);
    assert.equal(app.node("stat-queued").textContent, "2");
    app.node("labels-toggle").checked = false; await app.node("labels-toggle").fire("change");
    assert.equal(app.document.querySelector(".marker-label").hidden, true);
    app.answer("/api/map", mapData("PAUSED")); await app.dashboard.refresh(["map"]);
    assert.equal(app.node("info-restaurant").textContent, "Real Kitchen <b>");
    assert.match(app.node("restaurant-detail").textContent, /paused/);
    assert.equal(app.document.querySelectorAll(".marker[data-restaurant]").length, 1);
    app.answer("/api/map", { ok: true, restaurants: [], couriers: [], dispatchQueue: [], orderCounts: [] }); await app.dashboard.refresh(["map"]);
    assert.equal(app.document.querySelectorAll(".marker").length, 0);
    assert.equal(app.node("info-restaurant").textContent, "None selected"); assert.equal(app.node("map-empty").hidden, false);
    assert.equal(app.node("restaurant-detail").hidden, true);
    assert.doesNotMatch(source("map.html"), /data-restaurant="Boustan"|data-restaurant="Bei"|data-restaurant="Amir"|#11|#6/);
});

test("map ignores forged role, keeps customer actions on menus and prevents unauthorized controls", async function () {
    const app = setup("map", "customer", "?role=operator"); app.answer("/api/map", mapData()); await app.start();
    assert.equal(app.node("map-app").dataset.role, "customer"); assert.equal(app.node("reset-btn").disabled, true);
    await app.document.querySelector(".marker[data-restaurant]").fire("click");
    assert.match(app.node("restaurant-detail").querySelector("a").href, /^menus.html\?restaurant-name=Real%20Kitchen/);
    assert.equal(app.node("restaurant-detail").querySelectorAll("button.pause-btn").length, 0);
    assert.doesNotMatch(app.node("restaurant-detail").textContent, /#77/);
});

test("map pause/reopen uses the existing endpoints and backend name", async function () {
    const app = setup("map", "operator"); app.answer("/api/map", mapData("PAUSED")); await app.start();
    await app.document.querySelector(".marker[data-restaurant]").fire("click");
    app.answer("/api/restaurants/reopen", { ok: true, restaurant: { name: "Real Kitchen <b>", status: "open" } });
    app.answer("/api/map", mapData()); await app.node("restaurant-detail").querySelector(".action-btn").fire("click");
    assert.equal(app.requests.find(request => request.path === "/api/restaurants/reopen").body.get("restaurant-name"), "Real Kitchen <b>");
    assert.match(app.node("restaurant-detail").textContent, /open/);
});

for (const role of ["customer", "restaurant", "courier", "operator"]) {
    test("history " + role + " displays server states/totals and blocks already refunded orders", async function () {
        const app = setup("history", role);
        app.state.history = { ok: true, orders: [
            { orderId: "7", restaurantName: "Real Kitchen", state: "picked_up", updatedAt: null, totalCents: null },
            { orderId: "8", restaurantName: "Real Kitchen", state: "refunded", updatedAt: null, totalCents: role === "courier" ? null : 1234 }
        ], ledger: [] };
        app.answer("/api/history/summary", summary(8)); await app.start();
        assert.match(app.node("history-rows").textContent, /picked up/); assert.match(app.node("history-rows").textContent, /refunded/);
        if (role !== "courier") assert.match(app.node("history-rows").textContent, /12\.34/);
        else assert.doesNotMatch(app.node("history-rows").textContent, /12\.34/);
        assert.equal(app.node("refund-btn").disabled, true); assert.equal(app.node("refund-btn").hidden, true);
        assert.equal(app.node("summary-refund").hidden, !["customer", "operator"].includes(role));
        if (["customer", "operator"].includes(role)) assert.equal(app.node("summary-refund-amount").textContent, "-$12.34");
        assert.doesNotMatch(source("history.html"), /36\.96/);
        if (["customer", "operator"].includes(role)) assert.equal(app.node("summary-total").textContent, "$12.34");
        else assert.equal(app.requests.some(request => request.path.startsWith("/api/history/summary")), false);
        app.state.history = { ok: true, orders: [], ledger: [] }; await app.dashboard.refresh(["history"]);
        assert.equal(app.node("summary-section").hidden, true); assert.equal(app.node("history-empty").hidden, false);
        assert.equal(app.node("ledger-rows").children.length, 0);
    });
}

test("history overlapping summary selection never restores the older order", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [7, 8].map(id => ({ orderId: String(id), restaurantName: "Real Kitchen", state: "delivered", updatedAt: null, totalCents: 1234 }));
    app.answer("/api/history/summary", summary(8)); await app.start();
    let release; app.answer("/api/history/summary", new Promise(resolve => { release = resolve; }));
    const rows = app.document.querySelectorAll("#history-rows tr");
    const first = rows[0].fire("click"); await settle();
    app.answer("/api/history/summary", summary(8)); await rows[1].fire("click");
    release(summary(7)); await first;
    assert.match(app.node("summary-title").textContent, /Order #8/);
});

test("history ignores an older refresh after reset/empty data arrives", async function () {
    const app = setup("history", "operator"); await app.start();
    let release; app.answer("/api/history", new Promise(resolve => { release = resolve; }));
    const first = app.dashboard.refresh(["history"]); await settle();
    await app.dashboard.refresh(["history"]);
    release({ ok: true, orders: [{ orderId: "99", restaurantName: "Old", state: "ready", updatedAt: null, totalCents: null }], ledger: [] });
    await first; assert.equal(app.node("history-rows").children.length, 0); assert.equal(app.node("summary-section").hidden, true);
});

function assignedOperatorData(state = "ready", courierState = "OFFLINE") {
    const map = mapData();
    map.couriers = [{ courierId: "assigned@example.com", dutyStatus: courierState === "OFFLINE" ? "OFF_DUTY" : "ON_DUTY",
        deliveryState: courierState, latitude: 45.5, longitude: -73.5, assignedOrderId: 88 }];
    return { map, history: { ok: true, orders: [{ orderId: "88", restaurantName: "Assigned Kitchen <b>", state, totalCents: null }], ledger: [] } };
}

function answerOperator(app, data) {
    app.answer("/api/map", data.map);
    app.answer("/api/history", data.history);
}

test("operator joins actual stalled READY assignments by string ID without making queued orders eligible", async function () {
    const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
    const rows = app.node("stalled-rows").children;
    assert.equal(rows.length, 2);
    assert.match(rows[0].textContent, /#77.*Real Kitchen <b>.*Awaiting dispatch/);
    assert.equal(rows[0].querySelectorAll("button").length, 0);
    assert.match(rows[1].textContent, /#88.*Assigned Kitchen <b>.*Ready \/ stalled.*assigned@example.com \(offline\)/);
    assert.equal(rows[1].children[4].textContent, "-");
    assert.equal(rows[1].querySelector("button").disabled, false);
    assert.equal(app.requests.some(request => request.path === "/api/history"), true);
    assert.equal(app.timers.size, 1);
    assert.doesNotMatch(source("operator.html"), /Reassignment is not available/);
});

for (const [state, courierState] of [["picked_up", "OFFLINE"], ["delivered", "OFFLINE"], ["refunded", "OFFLINE"],
    ["ready", "ASSIGNED"], ["ready", "CARRYING"], ["ready", "IDLE"]]) {
    test("operator cannot reassign " + state + " / " + courierState, async function () {
        const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData(state, courierState)); await app.start();
        assert.equal(app.node("stalled-rows").querySelectorAll("button").length, 0);
        assert.equal(app.requests.some(request => request.options.method === "POST"), false);
    });
}

test("operator requires matching history and never enables a contradictory queued assignment", async function () {
    for (const missing of [true, false]) {
        const app = setup("operator", "operator"); const data = assignedOperatorData();
        if (missing) data.history.orders = [];
        else data.map.dispatchQueue.push({ orderId: "88", restaurantId: "r-actual", queueStatus: "QUEUED", queuePosition: 3 });
        answerOperator(app, data); await app.start();
        assert.equal(app.node("stalled-rows").querySelectorAll("button").length, 0);
    }
});

test("reassignment sends only the actual order ID once, blocks overlapping commands and refreshes map and operator data", async function () {
    const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
    let mapRefreshes = 0; app.dashboard.registerRefresh("map", async () => { mapRefreshes++; });
    let release; app.answer("/api/orders/reassign", new Promise(resolve => { release = resolve; }));
    const after = assignedOperatorData(); after.map.couriers[0].assignedOrderId = null;
    after.map.couriers.push({ courierId: "replacement@example.com", dutyStatus: "ON_DUTY",
        deliveryState: "ASSIGNED", latitude: 45.51, longitude: -73.51, assignedOrderId: 88 });
    answerOperator(app, after);
    const button = app.node("stalled-rows").querySelector("button");
    const command = button.fire("click"); await settle(); await button.fire("click");
    await app.node("reset-btn").fire("click"); await app.node("restaurant-rows").querySelector("button").fire("click");
    const posts = app.requests.filter(request => request.options.method === "POST");
    assert.equal(posts.length, 1); assert.equal(posts[0].path, "/api/orders/reassign");
    assert.equal(posts[0].body.toString(), "order-id=88");
    assert.equal(button.disabled, true); assert.equal(app.logs.some(entry => entry[0] === "Success"), false);
    assert.match(app.node("stalled-rows").textContent, /Ready \/ stalled/);
    release({ ok: true, orderId: "88", state: "ready", eventId: "reassign-event" }); await command;
    assert.equal(mapRefreshes, 1);
    assert.equal(app.node("stalled-rows").querySelectorAll("button").length, 0);
    assert.doesNotMatch(app.node("stalled-rows").textContent, /#88/);
    assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 1);
    assert.equal(app.timers.size, 1);
});

test("a successful replacement assignment is no longer presented as stalled", async function () {
    const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
    const after = assignedOperatorData(); after.map.couriers[0].assignedOrderId = null;
    after.map.couriers.push({ courierId: "replacement@example.com", dutyStatus: "ON_DUTY",
        deliveryState: "ASSIGNED", latitude: 45.51, longitude: -73.51, assignedOrderId: 88 });
    after.map.dispatchQueue = []; answerOperator(app, after);
    await app.node("stalled-rows").querySelector("button").fire("click");
    assert.equal(app.node("stalled-rows").children.length, 0);
    assert.equal(app.node("stalled-empty").hidden, false);
});

test("a rejected reassignment displays the backend error without fake success or state changes", async function () {
    const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
    app.answer("/api/orders/reassign", { ok: false, errors: [{ message: "Only a ready order can be reassigned." }] });
    answerOperator(app, assignedOperatorData());
    await app.node("stalled-rows").querySelector("button").fire("click");
    assert.match(app.node("page-message").textContent, /Only a ready order/);
    assert.equal(app.logs.some(entry => entry[0] === "Success"), false);
    assert.match(app.node("stalled-rows").textContent, /assigned@example.com/);
    assert.equal(app.node("stalled-rows").querySelector("button").disabled, false);
});

for (const failedRoute of ["/api/map", "/api/history"]) {
    test("operator partial " + failedRoute + " failure disables stale eligibility and later polling recovers", async function () {
        const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
        app.answer(failedRoute, new Error("read unavailable")); await app.poll();
        const button = app.node("stalled-rows").querySelector("button");
        assert.equal(button.disabled, true); await button.fire("click");
        assert.equal(app.requests.some(request => request.options.method === "POST"), false);
        assert.match(app.node("page-message").textContent, /Could not reach/);
        answerOperator(app, assignedOperatorData()); await app.poll();
        assert.equal(app.node("stalled-rows").querySelector("button").disabled, false);
        assert.equal(app.timers.size, 1);
    });
}

test("an old operator poll cannot restore assignments after reset and replacement reads do not overlap", async function () {
    const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
    let release; app.answer("/api/map", new Promise(resolve => { release = resolve; }));
    const polling = app.poll(); await settle();
    const reads = app.requests.filter(request => request.path === "/api/map").length;
    answerOperator(app, { map: { ok: true, restaurants: [], couriers: [], dispatchQueue: [], orderCounts: [] }, history: { ok: true, orders: [], ledger: [] } });
    const reset = app.node("reset-btn").fire("click"); await settle();
    assert.equal(app.requests.filter(request => request.path === "/api/map").length, reads);
    release(assignedOperatorData().map); await Promise.all([polling, reset]);
    assert.equal(app.node("stalled-rows").children.length, 0);
    assert.equal(app.node("stalled-empty").hidden, false); assert.equal(app.timers.size, 1);
});

test("operator session expiry stops polling and navigation prevents late reads from changing the page", async function () {
    const app = setup("operator", "operator"); answerOperator(app, assignedOperatorData()); await app.start();
    app.answer("/api/history", { ok: false, errors: [{ message: "Session expired" }] }, 401); await app.poll();
    assert.deepEqual(app.navigations, ["login.html"]); assert.equal(app.timers.size, 0);
    const second = setup("operator", "operator"); answerOperator(second, assignedOperatorData()); await second.start();
    let release; second.answer("/api/map", new Promise(resolve => { release = resolve; }));
    const polling = second.poll(); await settle(); second.lifecycle("pagehide");
    release({ ok: true, restaurants: [], couriers: [], dispatchQueue: [], orderCounts: [] }); await polling;
    assert.match(second.node("stalled-rows").textContent, /#88/); assert.equal(second.timers.size, 0);
});

for (const role of ["customer", "restaurant", "courier"]) {
    test(role + " cannot refund even a delivered order", async function () {
        const app = setup("history", role);
        app.state.history.orders = [{ orderId: "8", restaurantName: "Real Kitchen", state: "delivered", totalCents: role === "courier" ? null : 1234 }];
        if (role === "customer") app.answer("/api/history/summary", summary(8));
        await app.start(); await app.node("refund-btn").fire("click");
        assert.equal(app.node("refund-btn").hidden, true);
        assert.equal(app.requests.some(request => request.path === "/api/orders/refund"), false);
    });
}

for (const [state, total] of [["ready", null], ["picked_up", null], ["refunded", 1234], ["delivered", 0]]) {
    test("operator cannot refund " + state + " with total " + total, async function () {
        const app = setup("history", "operator");
        app.state.history.orders = [{ orderId: "8", restaurantName: "Real Kitchen", state, totalCents: total }];
        if (total !== null) app.answer("/api/history/summary", summary(8));
        await app.start(); await app.node("refund-btn").fire("click");
        assert.equal(app.node("refund-btn").disabled, true);
        assert.equal(app.requests.some(request => request.path === "/api/orders/refund"), false);
    });
}

test("failed refunds show the server error and a failed post-success refresh cannot reenable stale refund data", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [{ orderId: "8", restaurantName: "Real Kitchen", state: "delivered", totalCents: 1234 }];
    app.answer("/api/history/summary", summary(8)); await app.start();
    app.answer("/api/orders/refund", { ok: false, errors: [{ message: "This order has no refundable charge." }] }, 409);
    app.answer("/api/history/summary", summary(8)); await app.node("refund-btn").fire("click");
    assert.match(app.node("page-message").textContent, /no refundable charge/);
    assert.equal(app.logs.some(entry => entry[0] === "Success"), false);
    app.answer("/api/orders/refund", { ok: true, orderId: "8", state: "refunded" });
    app.answer("/api/history", new Error("refresh unavailable")); await app.node("refund-btn").fire("click");
    assert.equal(app.node("refund-btn").disabled, true);
    assert.match(app.node("page-message").textContent, /succeeded.*latest data/);
    app.state.history.orders[0].state = "refunded"; app.answer("/api/history/summary", summary(8)); await app.poll();
    assert.equal(app.node("refund-btn").hidden, true); assert.equal(app.node("summary-state").textContent, "refunded");
});

test("a late summary cannot restore a refundable state after a newer history response", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [7, 8].map(id => ({ orderId: String(id), restaurantName: "Real Kitchen", state: "delivered", totalCents: 1234 }));
    app.answer("/api/history/summary", summary(8)); await app.start();
    let release; app.answer("/api/history/summary", new Promise(resolve => { release = resolve; }));
    const selection = app.node("history-rows").children[0].fire("click"); await settle();
    assert.equal(app.node("refund-btn").disabled, true);
    app.state.history.orders = [{ ...app.state.history.orders[0], state: "refunded" }];
    app.answer("/api/history/summary", summary(7)); await app.dashboard.refresh(["history"]);
    release(summary(7)); await selection;
    assert.equal(app.node("summary-state").textContent, "refunded"); assert.equal(app.node("refund-btn").hidden, true);
    await app.node("refund-btn").fire("click");
    assert.equal(app.requests.some(request => request.path === "/api/orders/refund"), false);
});

test("reset clears selection and refund amounts even when an earlier summary is still pending", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [{ orderId: "8", restaurantName: "Real Kitchen", state: "delivered", totalCents: 1234 }];
    app.answer("/api/history/summary", summary(8)); await app.start();
    let release; app.answer("/api/history/summary", new Promise(resolve => { release = resolve; }));
    const selection = app.node("history-rows").children[0].fire("click"); await settle();
    app.state.history = { ok: true, orders: [], ledger: [] }; await app.page.command("RESET", "/api/reset", {}, "Reset confirmed");
    release(summary(8)); await selection;
    assert.equal(app.node("summary-section").hidden, true); assert.equal(app.node("summary-title").textContent, "");
    assert.equal(app.node("summary-refund-amount").textContent, ""); assert.equal(app.node("summary-lines").children.length, 0);
    assert.equal(app.node("refund-btn").hidden, true); assert.equal(app.node("refund-btn").disabled, true);
});

test("history navigation ignores pending summaries and does not create a polling timer for the old page", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [{ orderId: "8", restaurantName: "Real Kitchen", state: "delivered", totalCents: 1234 }];
    let release; app.answer("/api/history/summary", new Promise(resolve => { release = resolve; }));
    const initial = app.start(); await settle(); app.lifecycle("pagehide"); release(summary(8)); await initial;
    assert.equal(app.node("summary-section").hidden, true); assert.equal(app.node("refund-btn").disabled, true);
    assert.equal(app.timers.size, 0);
});

test("selecting an unbilled order clears the previous refund and remains selected after polling", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [{ orderId: "7", restaurantName: "Real Kitchen", state: "ready", totalCents: null },
        { orderId: "8", restaurantName: "Real Kitchen", state: "delivered", totalCents: 1234 }];
    app.answer("/api/history/summary", summary(8)); await app.start();
    assert.equal(app.node("refund-btn").disabled, false);
    await app.node("history-rows").children[0].fire("click");
    assert.equal(app.node("refund-btn").hidden, true); assert.equal(app.node("summary-section").hidden, true);
    await app.poll(); await app.node("refund-btn").fire("click");
    assert.equal(app.node("refund-btn").disabled, true);
    assert.equal(app.requests.some(request => request.path === "/api/orders/refund"), false);
});

test("refund uses the explicitly selected order rather than the default latest billed order", async function () {
    const app = setup("history", "operator");
    app.state.history.orders = [7, 8].map(id => ({ orderId: String(id), restaurantName: "Real Kitchen", state: "delivered", totalCents: 1234 }));
    app.answer("/api/history/summary", summary(8)); await app.start();
    app.answer("/api/history/summary", summary(7)); await app.node("history-rows").children[0].fire("click");
    app.answer("/api/orders/refund", { ok: false, errors: [{ message: "Refund refused" }] });
    app.answer("/api/history/summary", summary(7)); await app.node("refund-btn").fire("click");
    assert.equal(app.requests.find(request => request.path === "/api/orders/refund").body.toString(), "order-id=7");
    assert.match(app.node("summary-title").textContent, /Order #7/);
});

test("new dashboard and map contracts reject malformed successes without weakening existing checks", async function () {
    const app = setup("courier", "courier");
    app.answer("/api/courier/dashboard", { ok: true, courierState: "idle" });
    await assert.rejects(app.api.get("/api/courier/dashboard"), /incomplete/);
    const invalid = mapData(); invalid.restaurants[0].latitude = 1000; app.answer("/api/map", invalid);
    await assert.rejects(app.api.get("/api/map"), /incomplete/);
});

test("a successful courier command with a failed refresh disables stale commands until a poll recovers", async function () {
    const app = setup("courier", "courier"); await app.start();
    app.answer("/api/courier/dashboard", new Error("network unavailable"));
    await app.node("go-off-duty").fire("click");
    assert.equal(app.logs.filter(entry => entry[0] === "Success").length, 1);
    assert.match(app.node("page-message").textContent, /succeeded.*latest data/);
    assert.equal(app.node("go-off-duty").disabled, true);
    app.state.courier = courierData("offline"); await app.poll();
    assert.equal(app.node("state-badge").textContent, "offline");
    assert.equal(app.node("go-on-duty").disabled, false);
});

test("courier shows no assumed duty/order state before the first server read completes", async function () {
    const app = setup("courier", "courier");
    let release; app.answer("/api/courier/dashboard", new Promise(resolve => { release = resolve; }));
    const initial = app.start(); await settle();
    assert.equal(app.node("state-badge").textContent, "Loading");
    assert.ok(app.node("courier-app").querySelectorAll("[data-for]").every(node => node.hidden));
    release(courierData("idle")); await initial;
    assert.equal(app.node("state-badge").textContent, "idle");
});

test("offline retained assignment blocks duty until a refreshed snapshot shows operator release", async function () {
    const app = setup("courier", "courier");
    app.state.courier = courierData("assigned", null, courierOrder()); await app.start();
    assert.equal(app.node("go-off-duty").disabled, false);
    app.state.courier = courierData("offline", null, courierOrder());
    await app.node("go-off-duty").fire("click");
    assert.equal(app.node("state-badge").textContent, "offline");
    assert.equal(app.node("duty-status").textContent, "Off duty");
    assert.equal(app.node("order-id").textContent, "#77");
    for (const id of ["go-on-duty", "confirm-pickup", "confirm-delivery"]) {
        assert.equal(app.node(id).disabled, true); await app.node(id).fire("click");
    }
    assert.equal(app.requests.filter(request => request.options.method === "POST").length, 1);
    app.state.courier = courierData("offline"); await app.poll();
    assert.equal(app.node("state-badge").textContent, "offline");
    assert.equal(app.node("order-id").textContent, "-");
    assert.equal(app.node("go-on-duty").disabled, false);
});

test("offline retained assignment remains visible under the courier state visibility rules", async function () {
    const app = setup("courier", "courier");
    app.state.courier = courierData("offline", null, courierOrder()); await app.start();
    const card = app.node("order-id").closest("section");
    for (const node of [card, card.querySelectorAll("h2").find(node => node.textContent === "Your current order"), app.node("order-badge")]) {
        assert.equal(node.hidden, false);
        assert.ok(node.dataset.for.split(/\s+/).includes(app.node("courier-app").dataset.view));
    }
    assert.match(app.document.querySelector('section[data-for="offline"] .card-text').textContent, /reassigned/);
    app.state.courier = courierData("offline"); await app.poll();
    assert.equal(card.hidden, true);
    assert.match(app.document.querySelector('section[data-for="offline"] .card-text').textContent, /Go on duty/);
});

test("a rejected duty request preserves the retained backend assignment and reports no success", async function () {
    const app = setup("courier", "courier"); app.state.courier = courierData("offline"); await app.start();
    app.state.courier = courierData("offline", null, courierOrder());
    app.answer("/api/courier/on-duty", { ok: false, errors: [{ message: "The stalled order must be reassigned before this courier can go on duty." }] });
    await app.node("go-on-duty").fire("click");
    assert.match(app.node("page-message").textContent, /stalled order must be reassigned/);
    assert.equal(app.logs.some(entry => entry[0] === "Success"), false);
    assert.equal(app.node("state-badge").textContent, "offline");
    assert.equal(app.node("order-id").textContent, "#77");
    assert.equal(app.node("go-on-duty").disabled, true);
});

test("map projection excludes hidden offline couriers through refresh and reset", async function () {
    const app = setup("map", "operator");
    const data = mapData();
    data.couriers = [{ courierId: "visible@example.com", dutyStatus: "ON_DUTY", deliveryState: "IDLE",
        latitude: 46, longitude: -73, assignedOrderId: null }];
    app.answer("/api/map", data); await app.start();
    function positions() {
        return app.document.querySelectorAll(".marker").map(marker => [marker.style.left, marker.style.top]);
    }
    const before = positions();
    data.couriers.push({ courierId: "hidden@example.com", dutyStatus: "OFF_DUTY", deliveryState: "OFFLINE",
        latitude: -45, longitude: 100, assignedOrderId: "77" });
    app.answer("/api/map", data); await app.poll();
    assert.deepEqual(positions(), before);
    assert.deepEqual(app.document.querySelectorAll(".marker-courier").map(marker => marker.dataset.courier), ["visible@example.com"]);
    app.answer("/api/map", { ok: true, restaurants: [], couriers: [data.couriers[1]], dispatchQueue: [], orderCounts: [] });
    await app.node("reset-btn").fire("click");
    assert.equal(app.document.querySelectorAll(".marker").length, 0);
    assert.equal(app.node("map-empty").hidden, false);
});

for (const [page, route] of [["courier", "/api/courier/dashboard"], ["map", "/api/map"]]) {
    test(page + " failed poll disables stale actions until a successful read", async function () {
        const app = setup(page, page === "courier" ? "courier" : "operator"); await app.start();
        if (page === "map") await app.document.querySelector(".marker[data-restaurant]").fire("click");
        function action() {
            return page === "courier" ? app.node("go-off-duty") : app.node("restaurant-detail").querySelector(".pause-btn");
        }
        assert.equal(action().disabled, false);
        app.answer(route, new Error("read unavailable")); await app.poll();
        assert.equal(action().disabled, true); await action().fire("click");
        assert.equal(app.requests.some(request => request.options.method === "POST"), false);
        assert.match(app.node("page-message").textContent, /Could not reach/);
        await app.poll();
        assert.equal(action().disabled, false);
        assert.equal(app.timers.size, 1);
    });
}
