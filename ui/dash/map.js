(async function () {
    const page = window.GitHungryPage;
    const api = window.GitHungryApi;
    const dashboard = window.GitHungryDashboard;
    let identity;
    try { identity = (await api.get("/api/session")).session; }
    catch (failure) { page.error("SESSION", failure); return; }
    document.querySelector(".user-info span").textContent = identity.email;
    document.getElementById("info-email").textContent = identity.email;
    document.getElementById("info-role").textContent = identity.role;
    document.getElementById("map-app").dataset.role = identity.role;
    const canvas = document.querySelector(".map-canvas");
    const detail = document.getElementById("restaurant-detail");
    const labels = document.getElementById("labels-toggle");
    const reset = document.getElementById("reset-btn");
    let snapshot = { restaurants: [], couriers: [], dispatchQueue: [], orderCounts: [] };
    let selectedId = null;
    let busy = false;
    let reading = null;
    let commandVersion = 0;
    let fresh = false;

    // Leave room for dots and labels without changing geographic directions.
    function projection(points) {
        if (!points.length) return function () { return { left: "50%", top: "50%" }; };
        const latitudes = points.map(function (point) { return point.latitude; });
        const longitudes = points.map(function (point) { return point.longitude; });
        const minLat = Math.min.apply(null, latitudes), maxLat = Math.max.apply(null, latitudes);
        const minLon = Math.min.apply(null, longitudes), maxLon = Math.max.apply(null, longitudes);
        return function (point) {
            const left = maxLon === minLon ? 50 : 18 + 64 * (point.longitude - minLon) / (maxLon - minLon);
            const top = maxLat === minLat ? 50 : 18 + 64 * (maxLat - point.latitude) / (maxLat - minLat);
            return { left: left + "%", top: top + "%" };
        };
    }
    function dispatchWaiting(restaurant) {
        return snapshot.dispatchQueue.filter(function (entry) { return entry.restaurantId === restaurant.restaurantId; });
    }
    function countsFor(restaurant) {
        return snapshot.orderCounts.find(function (entry) { return entry.restaurantId === restaurant.restaurantId; });
    }
    function selectRestaurant(id) {
        const restaurant = snapshot.restaurants.find(function (value) { return value.restaurantId === id; });
        selectedId = restaurant ? id : null;
        detail.replaceChildren(); detail.hidden = !restaurant;
        document.getElementById("details-panel").hidden = !!restaurant;
        document.getElementById("info-restaurant").textContent = restaurant?.name || "None selected";
        const counts = restaurant ? countsFor(restaurant) : null;
        ["queued", "preparing", "ready"].forEach(function (key) {
            document.getElementById("stat-" + key).textContent = String(counts?.[key] ?? "-");
        });
        canvas.querySelectorAll(".marker[data-restaurant]").forEach(function (marker) {
            marker.classList.toggle("selected", marker.dataset.restaurant === selectedId);
        });
        if (!restaurant) return;
        const state = restaurant.status.toLowerCase();
        const top = page.element("div", "detail-top");
        const close = page.element("button", "detail-close", "Close"); close.type = "button";
        close.addEventListener("click", function () { selectRestaurant(null); });
        top.append(page.element("h2", "card-title", restaurant.name), page.element("span", "badge badge-" + state, state), close);
        detail.append(top, page.element("p", "card-text", dispatchWaiting(restaurant).length + " awaiting courier dispatch."));
        if (identity.role === "operator" || (identity.role === "restaurant" && identity.restaurantName === restaurant.name)) {
            const list = page.element("ul", "order-list");
            dispatchWaiting(restaurant).forEach(function (entry) {
                const row = page.element("li");
                row.append(page.element("span", "", "#" + entry.orderId), page.element("span", "order-note", "Dispatch position " + entry.queuePosition));
                list.appendChild(row);
            });
            detail.appendChild(list);
        }
        const actions = page.element("div", "detail-actions");
        if (identity.role === "customer" && state === "open") {
            const link = page.element("a", "action-btn", "View menu");
            link.href = "menus.html?restaurant-name=" + encodeURIComponent(restaurant.name);
            actions.appendChild(link);
        }
        if (identity.role === "operator" || (identity.role === "restaurant" && identity.restaurantName === restaurant.name && state === "open")) {
            const action = state === "open" ? "pause" : "reopen";
            const button = page.element("button", state === "open" ? "pause-btn" : "action-btn", state === "open" ? "Pause restaurant" : "Reopen restaurant");
            button.type = "button"; button.disabled = busy || !fresh;
            button.addEventListener("click", function () {
                if (!button.disabled) return command(action.toUpperCase() + "_RESTAURANT", "/api/restaurants/" + action, { "restaurant-name": restaurant.name });
            });
            actions.appendChild(button);
        }
        detail.appendChild(actions);
    }
    function showLabels() {
        canvas.querySelectorAll(".marker-label").forEach(function (label) { label.hidden = !labels.checked; });
        placeLabels();
    }
    function placeLabels() {
        const width = canvas.clientWidth, height = canvas.clientHeight;
        if (!width || !height || !labels.checked) return;
        const markers = Array.from(canvas.querySelectorAll(".marker"));
        const dots = markers.map(function (marker) {
            const x = parseFloat(marker.style.left) * width / 100;
            const y = parseFloat(marker.style.top) * height / 100;
            return { x: x - 15, y: y - 15, width: 30, height: 30 };
        });
        const occupied = dots.slice();
        function overlap(a, b) {
            return Math.max(0, Math.min(a.x + a.width, b.x + b.width) - Math.max(a.x, b.x))
                * Math.max(0, Math.min(a.y + a.height, b.y + b.height) - Math.max(a.y, b.y));
        }
        markers.forEach(function (marker, index) {
            const label = marker.querySelector(".marker-label");
            const x = dots[index].x + 15, y = dots[index].y + 15;
            label.style.maxWidth = Math.min(160, width - 32) + "px";
            const w = label.offsetWidth, h = label.offsetHeight;
            const right = x + 20, left = x - 20 - w;
            const sides = x > width / 2 ? [left, right] : [right, left];
            let best = null, score = Infinity;
            // Move labels, never dots. Try nearby rows before using a more distant gap.
            for (const offset of [0, -1, 1, -2, 2, -3, 3]) {
                for (const side of sides) {
                    const box = { x: Math.max(8, Math.min(width - w - 8, side)),
                        y: Math.max(8, Math.min(height - h - 8, y - h / 2 + offset * (h + 8))), width: w, height: h };
                    const area = occupied.reduce(function (sum, other) { return sum + overlap(box, other); }, 0);
                    if (area < score) { best = box; score = area; }
                }
                if (score === 0) break;
            }
            label.style.left = best.x - x + 11 + "px";
            label.style.top = best.y - y + 11 + "px";
            occupied.push(best);
        });
    }
    async function load(version) {
        const command = commandVersion;
        if (reading) await reading.catch(function () {});
        if (!dashboard.isRefreshCurrent("map", version)) return;
        const request = api.get("/api/map"); reading = request;
        try {
            const data = await request;
            if (command !== commandVersion || !dashboard.isRefreshCurrent("map", version)) return;
            fresh = true;
            snapshot = data;
            const located = function (point) {
                return Number.isFinite(point.latitude) && Math.abs(point.latitude) <= 90
                    && Number.isFinite(point.longitude) && Math.abs(point.longitude) <= 180;
            };
            // Number the full stable ID collection before hiding offline couriers.
            const courierIds = data.couriers.map(function (courier) { return courier.courierId; }).sort();
            const couriers = data.couriers.filter(function (courier) {
                return courier.dutyStatus === "ON_DUTY" && courier.deliveryState !== "OFFLINE";
            });
            const points = data.restaurants.concat(couriers).filter(located);
            const project = projection(points);
            canvas.querySelectorAll(".marker").forEach(function (marker) { marker.remove(); });
            data.restaurants.filter(located).forEach(function (restaurant) {
                const marker = page.element("button", "marker"); marker.type = "button";
                const position = project(restaurant), count = countsFor(restaurant)?.queued ?? "-";
                marker.dataset.restaurant = restaurant.restaurantId;
                marker.style.left = position.left; marker.style.top = position.top;
                marker.classList.toggle("label-left", parseFloat(position.left) > 50);
                marker.title = restaurant.name + ": " + restaurant.status.toLowerCase() + ", " + count + " queued for preparation";
                const band = restaurant.status === "PAUSED" || count >= 6 ? "long" : count >= 3 ? "building" : "short";
                marker.append(page.element("span", "marker-dot dot-" + band), page.element("span", "marker-label", restaurant.name + " - " + count + " queued"));
                marker.addEventListener("click", function () { selectRestaurant(restaurant.restaurantId); });
                canvas.appendChild(marker);
            });
            couriers.filter(located).forEach(function (courier) {
                const marker = page.element("div", "marker marker-courier");
                const state = courier.deliveryState.toLowerCase(), position = project(courier);
                marker.dataset.courier = courier.courierId;
                marker.style.left = position.left; marker.style.top = position.top;
                marker.classList.toggle("label-left", parseFloat(position.left) > 50);
                marker.title = courier.courierId + ": " + state + " (" + courier.latitude + ", " + courier.longitude + ")";
                marker.setAttribute("aria-label", marker.title);
                const name = "Courier " + (courierIds.indexOf(courier.courierId) + 1);
                marker.append(page.element("span", "courier-dot courier-" + state), page.element("span", "marker-label", name + " \u00b7 " + state));
                canvas.appendChild(marker);
            });
            document.getElementById("map-empty").hidden = points.length > 0;
            selectRestaurant(selectedId); showLabels();
        } catch (failure) {
            if (command === commandVersion && dashboard.isRefreshCurrent("map", version)) {
                fresh = false;
                selectRestaurant(selectedId);
            }
            throw failure;
        } finally { if (reading === request) reading = null; }
    }
    async function command(action, path, parameters) {
        if (busy) return;
        busy = true; ++commandVersion; fresh = false; reset.disabled = true; selectRestaurant(selectedId); page.message("");
        try { await page.command(action, path, parameters, action === "RESET" ? "Simulator restored to its initial state" : "Restaurant updated"); }
        catch (failure) {
            await dashboard.refresh(["map"]).catch(function () {});
            page.error(action, failure);
        } finally {
            busy = false; reset.disabled = identity.role !== "operator"; selectRestaurant(selectedId);
        }
    }
    labels.addEventListener("change", showLabels);
    window.addEventListener("resize", placeLabels);
    reset.disabled = identity.role !== "operator";
    reset.addEventListener("click", function () { if (!reset.disabled) return command("RESET", "/api/reset", {}); });
    dashboard.registerRefresh("map", load);
    try { await dashboard.refresh(["map"]); }
    catch (failure) { page.error("MAP", failure); }
    dashboard.startPolling("map", "MAP", function () { return !busy; });
})();
