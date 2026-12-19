(function () {
    'use strict';

    var bridge = window.FFMapBridge || {
        onReady: function () {},
        onRouteClick: function () {},
        onMapClick: function () {}
    };

    // ---------- WGS-84 / GCJ-02 ----------
    var A = 6378245.0;
    var EE = 0.00669342162296594323;

    function outOfChina(lat, lng) {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }

    function transformLat(x, y) {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
        return ret;
    }

    function transformLng(x, y) {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
        ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
        ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
        ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
        return ret;
    }

    function wgs84ToGcj02(lat, lng) {
        if (outOfChina(lat, lng)) return [lat, lng];
        var dLat = transformLat(lng - 105.0, lat - 35.0);
        var dLng = transformLng(lng - 105.0, lat - 35.0);
        var radLat = lat / 180.0 * Math.PI;
        var magic = Math.sin(radLat);
        magic = 1 - EE * magic * magic;
        var sqrtMagic = Math.sqrt(magic);
        var gLat = lat + (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI);
        var gLng = lng + (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * Math.PI);
        return [gLat, gLng];
    }

    function gcj02ToWgs84(lat, lng) {
        if (outOfChina(lat, lng)) return [lat, lng];
        var dLat = transformLat(lng - 105.0, lat - 35.0);
        var dLng = transformLng(lng - 105.0, lat - 35.0);
        var radLat = lat / 180.0 * Math.PI;
        var magic = Math.sin(radLat);
        magic = 1 - EE * magic * magic;
        var sqrtMagic = Math.sqrt(magic);
        var dLatM = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * Math.PI);
        var dLngM = (dLng * 180.0) / (A / sqrtMagic * Math.cos(radLat) * Math.PI);
        var guessLat = lat - dLatM;
        var guessLng = lng - dLngM;
        for (var i = 0; i < 6; i++) {
            var forward = wgs84ToGcj02(guessLat, guessLng);
            guessLat -= forward[0] - lat;
            guessLng -= forward[1] - lng;
        }
        return [guessLat, guessLng];
    }

    // ---------- Map ----------
    var map = L.map('map', {
        zoomControl: false,
        attributionControl: false,
        preferCanvas: true,
        zoomSnap: 0.25,
        minZoom: 3,
        maxZoom: 19
    }).setView([31.2304, 121.4737], 12);

    var hazardZoneLayer = L.layerGroup().addTo(map);
    var routesLayer = L.layerGroup().addTo(map);
    var labelsLayer = L.layerGroup().addTo(map);
    var hazardMarkerLayer = L.layerGroup().addTo(map);
    var markersLayer = L.layerGroup().addTo(map);
    var vehicleLayer = L.layerGroup().addTo(map);

    var basemap = 'amap';
    var tileLayer = null;
    var currentContent = null;
    var contentBounds = null;
    var routeCount = 0;
    var pickMode = false;
    var userMoved = false;
    var lastFollow = false;
    var vehicleLatLng = null;
    var vehicleMarker = null;
    var vehicleAccuracyCircle = null;
    var lastPrepared = [];
    var lastPayload = null;
    var lastLabelRects = [];
    var lastMarkerRects = [];
    var autoFit = false;
    // Padding hidden by the Compose overlays, in WebView CSS pixels.
    var viewInsets = {
        top: 214,
        bottom: Math.round(window.innerHeight * 0.5)
    };

    function toDisplay(lat, lng) {
        return basemap === 'amap' ? wgs84ToGcj02(lat, lng) : [lat, lng];
    }

    function toCanonical(lat, lng) {
        return basemap === 'amap' ? gcj02ToWgs84(lat, lng) : [lat, lng];
    }

    function toDisplayLatLng(lat, lng) {
        var p = toDisplay(lat, lng);
        return L.latLng(p[0], p[1]);
    }

    function escapeHtml(value) {
        return String(value == null ? '' : value).replace(/[&<>"']/g, function (ch) {
            switch (ch) {
                case '&': return '&amp;';
                case '<': return '&lt;';
                case '>': return '&gt;';
                case '"': return '&quot;';
                default: return '&#39;';
            }
        });
    }

    function convertPath(points) {
        if (!Array.isArray(points)) return [];
        var out = [];
        for (var i = 0; i < points.length; i++) {
            var p = points[i];
            if (!p || typeof p[0] !== 'number' || typeof p[1] !== 'number') continue;
            out.push(toDisplayLatLng(p[0], p[1]));
        }
        return out;
    }

    function ensureBasemap(style) {
        var next = style === 'osm' ? 'osm' : 'amap';
        if (tileLayer && basemap === next) return;
        if (tileLayer) {
            map.removeLayer(tileLayer);
            tileLayer = null;
        }
        basemap = next;
        if (basemap === 'osm') {
            tileLayer = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
                maxZoom: 19,
                maxNativeZoom: 19,
                updateWhenIdle: true,
                crossOrigin: false
            });
        } else {
            tileLayer = L.tileLayer('https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}', {
                subdomains: '1234',
                maxZoom: 19,
                maxNativeZoom: 18,
                updateWhenIdle: true
            });
        }
        tileLayer.addTo(map);
        if (tileLayer.bringToBack) tileLayer.bringToBack();
    }

    function trafficColor(status) {
        switch (status) {
            case 'slow': return '#F5A524';
            case 'congested': return '#F04438';
            case 'severe': return '#B42318';
            case 'smooth': return '#16A36A';
            default: return '#64748B';
        }
    }

    function distanceMeters(a, b) {
        var R = 6371008.8;
        var lat1 = a.lat * Math.PI / 180;
        var lat2 = b.lat * Math.PI / 180;
        var dLat = lat2 - lat1;
        var dLng = (b.lng - a.lng) * Math.PI / 180;
        var h = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * R * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    function pointAtFraction(points, fraction) {
        if (!points.length) return null;
        if (points.length === 1) return points[0];
        var lengths = [0];
        var total = 0;
        for (var i = 1; i < points.length; i++) {
            total += distanceMeters(points[i - 1], points[i]);
            lengths.push(total);
        }
        if (total <= 0) return points[0];
        var target = Math.max(0, Math.min(1, fraction)) * total;
        for (var j = 1; j < points.length; j++) {
            if (target <= lengths[j]) {
                var segment = lengths[j] - lengths[j - 1];
                var t = segment <= 0 ? 0 : (target - lengths[j - 1]) / segment;
                return L.latLng(
                    points[j - 1].lat + (points[j].lat - points[j - 1].lat) * t,
                    points[j - 1].lng + (points[j].lng - points[j - 1].lng) * t
                );
            }
        }
        return points[points.length - 1];
    }

    function bindRouteClick(layer, routeId) {
        layer.on('click', function (event) {
            if (pickMode) {
                var c = toCanonical(event.latlng.lat, event.latlng.lng);
                bridge.onMapClick(c[0], c[1]);
            } else {
                bridge.onRouteClick(routeId);
            }
        });
    }

    function drawRoutes(payload) {
        routeCount = 0;
        var routes = Array.isArray(payload.routes) ? payload.routes : [];
        var prepared = [];
        for (var i = 0; i < routes.length; i++) {
            var route = routes[i];
            var path = convertPath(route.path);
            if (path.length < 2) continue;
            var segments = [];
            if (Array.isArray(route.segments)) {
                for (var s = 0; s < route.segments.length; s++) {
                    var seg = route.segments[s];
                    var segPath = convertPath(seg.points);
                    if (segPath.length >= 2) {
                        segments.push({ status: seg.status, path: segPath });
                    }
                }
            }
            prepared.push({ data: route, path: path, segments: segments });
            routeCount++;
        }

        // Unselected routes first, selected route last so it sits on top.
        for (var pass = 0; pass < 2; pass++) {
            for (var p = 0; p < prepared.length; p++) {
                var item = prepared[p];
                var selected = !!item.data.selected;
                if ((pass === 0 && selected) || (pass === 1 && !selected)) continue;
                var color = item.data.color || '#1668F2';

                var casing = L.polyline(item.path, {
                    color: '#FFFFFF',
                    weight: selected ? 9.5 : 7.5,
                    opacity: selected ? 0.96 : 0.76,
                    lineCap: 'round',
                    lineJoin: 'round',
                    interactive: false
                }).addTo(routesLayer);

                var base = L.polyline(item.path, {
                    color: color,
                    weight: selected ? 6.0 : 5.0,
                    opacity: selected ? 0.94 : 0.72,
                    lineCap: 'round',
                    lineJoin: 'round',
                    bubblingMouseEvents: false
                }).addTo(routesLayer);
                bindRouteClick(base, item.data.id);

                if (selected) {
                    for (var k = 0; k < item.segments.length; k++) {
                        var traffic = item.segments[k];
                        var overlay = L.polyline(traffic.path, {
                            color: trafficColor(traffic.status),
                            weight: 6.0,
                            opacity: 0.97,
                            lineCap: 'round',
                            lineJoin: 'round',
                            bubblingMouseEvents: false
                        }).addTo(routesLayer);
                        bindRouteClick(overlay, item.data.id);
                    }
                }
                // Keep references alive only on the local item.
                item.casing = casing;
                item.base = base;
            }
        }

        return prepared;
    }

    function labelRect(cx, cy, halfWidth, halfHeight) {
        return {
            left: cx - halfWidth,
            right: cx + halfWidth,
            top: cy - halfHeight,
            bottom: cy + halfHeight
        };
    }

    function rectsOverlap(a, b, padding) {
        return a.left < b.right + padding && a.right > b.left - padding &&
            a.top < b.bottom + padding && a.bottom > b.top - padding;
    }

    /**
     * Labels are placed in screen space after the camera has settled, so
     * collision avoidance works for every zoom level. Each route tries a few
     * positions along its line; the selected route chooses first.
     */
    function drawLabels() {
        labelsLayer.clearLayers();
        lastLabelRects = [];
        lastMarkerRects = [];
        if (!lastPayload || lastPrepared.length === 0) return;
        var placedRects = [];
        var markerRects = [];
        var size = map.getSize();

        function withMarkerRect(lat, lng, halfWidth, halfHeight, offsetY) {
            var pt = map.latLngToContainerPoint(toDisplayLatLng(lat, lng));
            markerRects.push(labelRect(pt.x, pt.y + offsetY, halfWidth, halfHeight));
        }
        if (lastPayload.destination && typeof lastPayload.destination.lat === 'number') {
            withMarkerRect(lastPayload.destination.lat, lastPayload.destination.lng, 21, 25, -15);
        }
        if (lastPayload.origin && typeof lastPayload.origin.lat === 'number') {
            withMarkerRect(lastPayload.origin.lat, lastPayload.origin.lng, 17, 17, 0);
        }
        var labelOrder = lastPrepared.slice().sort(function (a, b) {
            return (b.data.selected ? 1 : 0) - (a.data.selected ? 1 : 0);
        });
        var candidates = [0.5, 0.42, 0.58, 0.36, 0.64, 0.3, 0.7];

        for (var l = 0; l < labelOrder.length; l++) {
            var entry = labelOrder[l];
            var data = entry.data;
            var selectedLabel = !!data.selected;
            // The selected route gets the full "number + time" pill; other
            // routes use a compact numbered dot so the small map viewport is
            // not crowded by three wide pills.
            var halfWidth = selectedLabel ? 45 : 16;
            var halfHeight = selectedLabel ? 15 : 16;
            var bestPoint = null;
            var bestRect = null;
            var bestCost = Infinity;
            for (var c = 0; c < candidates.length; c++) {
                var fraction = candidates[c];
                var point = pointAtFraction(entry.path, fraction);
                if (!point) continue;
                var px = map.latLngToContainerPoint(point);
                var rect = labelRect(px.x, px.y, halfWidth, halfHeight);
                var cost = Math.abs(fraction - 0.5) * 90;
                for (var m = 0; m < markerRects.length; m++) {
                    if (rectsOverlap(rect, markerRects[m], 6)) cost += 10000;
                }
                for (var p = 0; p < placedRects.length; p++) {
                    if (rectsOverlap(rect, placedRects[p], 5)) cost += 10000;
                }
                if (px.y < viewInsets.top + halfHeight + 4 ||
                    px.y > size.y - viewInsets.bottom - halfHeight - 4) {
                    cost += 100000;
                }
                if (cost < bestCost) {
                    bestCost = cost;
                    bestPoint = point;
                    bestRect = rect;
                }
            }
            if (!bestPoint) continue;
            placedRects.push(bestRect);
            var color = data.color || '#1668F2';
            var labelHtml;
            var iconClass;
            if (selectedLabel) {
                labelHtml =
                    '<div class="route-label selected" style="--c:' + color + '">' +
                    '<span class="badge">' + (data.number || 1) + '</span>' +
                    '<span class="time">' + (data.durationLabel || '') + '</span>' +
                    '</div>';
                iconClass = 'route-label-wrap';
            } else {
                labelHtml =
                    '<div class="route-dot" style="--c:' + color + '">' +
                    (data.number || 1) +
                    '</div>';
                iconClass = 'route-dot-wrap';
            }
            var icon = L.divIcon({
                className: iconClass,
                html: labelHtml,
                iconSize: [0, 0],
                iconAnchor: [0, 0]
            });
            var routeMarker = L.marker(bestPoint, {
                icon: icon,
                interactive: true,
                keyboard: false,
                zIndexOffset: selectedLabel ? 700 : 300
            }).addTo(labelsLayer);
            bindRouteClick(routeMarker, data.id);
        }
        lastLabelRects = placedRects;
        lastMarkerRects = markerRects;
    }

    function drawMarkers(payload) {
        if (payload.origin && typeof payload.origin.lat === 'number') {
            var originLatLng = toDisplayLatLng(payload.origin.lat, payload.origin.lng);
            var originIcon = L.divIcon({
                className: 'origin-icon-wrap',
                html: '<div class="origin-marker">起</div>',
                iconSize: [26, 26],
                iconAnchor: [13, 13]
            });
            L.marker(originLatLng, {
                icon: originIcon,
                interactive: false,
                keyboard: false,
                zIndexOffset: 800
            }).addTo(markersLayer);
            if (contentBounds) contentBounds.extend(originLatLng);
        }
        if (payload.destination && typeof payload.destination.lat === 'number') {
            var destinationLatLng = toDisplayLatLng(payload.destination.lat, payload.destination.lng);
            var destinationIcon = L.divIcon({
                className: 'dest-icon-wrap',
                html: '<div class="dest-marker"><div class="dest-bubble">终</div><div class="dest-tail"></div></div>',
                iconSize: [32, 42],
                iconAnchor: [16, 40]
            });
            L.marker(destinationLatLng, {
                icon: destinationIcon,
                interactive: false,
                keyboard: false,
                zIndexOffset: 900
            }).addTo(markersLayer);
            if (contentBounds) contentBounds.extend(destinationLatLng);
        }
    }

    /**
     * Lane-change warnings for the selected route. Right-side merge junctions
     * use a solid orange marker and orange approach halo; turns use outlined
     * indigo/cyan markers so the two categories are distinct at a glance.
     */
    function drawHazardZones(payload) {
        hazardZoneLayer.clearLayers();
        var hazards = Array.isArray(payload.hazards) ? payload.hazards : [];
        for (var i = 0; i < hazards.length; i++) {
            var hazard = hazards[i];
            if (typeof hazard.lat !== 'number' || typeof hazard.lng !== 'number') continue;
            var color = hazard.color || '#EA580C';
            var latLng = toDisplayLatLng(hazard.lat, hazard.lng);
            var zone = convertPath(hazard.zone);
            if (zone.length >= 2) {
                L.polyline(zone, {
                    color: color,
                    weight: 16,
                    opacity: 0.26,
                    lineCap: 'round',
                    lineJoin: 'round',
                    interactive: false
                }).addTo(hazardZoneLayer);
                L.polyline(zone, {
                    color: color,
                    weight: 6.5,
                    opacity: 0.82,
                    dashArray: '2 9',
                    lineCap: 'round',
                    interactive: false
                }).addTo(routesLayer);
            }
            var radius = Number(hazard.radiusMeters) || 80;
            L.circle(latLng, {
                radius: radius,
                color: color,
                weight: 2,
                opacity: 0.72,
                dashArray: '5 5',
                fillColor: color,
                fillOpacity: 0.10,
                interactive: false
            }).addTo(hazardZoneLayer);

        }
    }

    /**
     * Hazard pills are laid out in screen space after route labels have been
     * placed. Right-side merges claim the best position first, then turns.
     * Each pill can shift around its anchor so it does not cover a route label
     * or another marker.
     */
    function drawHazardPills() {
        hazardMarkerLayer.clearLayers();
        if (!lastPayload || !Array.isArray(lastPayload.hazards)) return;
        var hazards = lastPayload.hazards.slice().sort(function (a, b) {
            return (a.type === 'right_merge' ? 0 : 1) - (b.type === 'right_merge' ? 0 : 1);
        });
        var avoid = [];
        for (var i = 0; i < lastMarkerRects.length; i++) avoid.push(lastMarkerRects[i]);
        for (var j = 0; j < lastLabelRects.length; j++) avoid.push(lastLabelRects[j]);
        var offsets = [];
        var dxs = [0, -48, 48, -72, 72, -96, 96];
        var dys = [0, -28, 28, -54, 54, -80, 80];
        for (var ox = 0; ox < dxs.length; ox++) {
            for (var oy = 0; oy < dys.length; oy++) {
                offsets.push([dxs[ox], dys[oy]]);
            }
        }
        var placed = [];
        var size = map.getSize();
        for (var h = 0; h < hazards.length; h++) {
            var hazard = hazards[h];
            if (!hazard ||
                typeof hazard.lat !== 'number' ||
                typeof hazard.lng !== 'number') continue;
            var color = hazard.color || '#EA580C';
            var latLng = toDisplayLatLng(hazard.lat, hazard.lng);
            var base = map.latLngToContainerPoint(latLng);
            var isMerge = hazard.type === 'right_merge';
            var halfWidth = isMerge ? 17 : 13;
            var halfHeight = isMerge ? 17 : 13;
            var bestOffset = offsets[0];
            var bestRect = null;
            var bestCost = Infinity;
            for (var o = 0; o < offsets.length; o++) {
                var dx = offsets[o][0];
                var dy = offsets[o][1];
                // Badges are centred on their anchor (plus any offset chosen
                // to avoid other markers), matching the CSS transform below.
                var rect = labelRect(base.x + dx, base.y + dy, halfWidth, halfHeight);
                var cost = Math.abs(dx) + Math.abs(dy) * 0.6;
                if (rect.top < viewInsets.top + 4 ||
                    rect.bottom > size.y - viewInsets.bottom - 4) {
                    // Never sacrifice visibility just to avoid a label.
                    cost += 100000;
                }
                for (var a = 0; a < avoid.length; a++) {
                    if (rectsOverlap(rect, avoid[a], 4)) cost += 10000;
                }
                for (var p = 0; p < placed.length; p++) {
                    if (rectsOverlap(rect, placed[p], 4)) cost += 10000;
                }
                if (cost < bestCost) {
                    bestCost = cost;
                    bestOffset = offsets[o];
                    bestRect = rect;
                }
            }
            if (!bestRect) continue;
            placed.push(bestRect);
            var html = '<div class="hazard-badge hazard-' + escapeHtml(hazard.type || '') +
                (isMerge ? ' merge' : '') +
                '" style="--hc:' + escapeHtml(color) +
                ';--ox:' + bestOffset[0] + 'px;--oy:' + bestOffset[1] + 'px">' +
                escapeHtml(hazard.glyph || '!') +
                '</div>';
            var icon = L.divIcon({
                className: 'hazard-icon-wrap',
                html: html,
                iconSize: [0, 0],
                iconAnchor: [0, 0]
            });
            L.marker(latLng, {
                icon: icon,
                interactive: false,
                keyboard: false,
                zIndexOffset: 1100
            }).addTo(hazardMarkerLayer);
        }
    }

    function scheduleOverlayLayout() {
        window.requestAnimationFrame(function () {
            drawLabels();
            // Route labels settle first; hazard badges then shift around them
            // so the time comparison stays readable while every warning
            // remains visible on screen.
            window.requestAnimationFrame(drawHazardPills);
        });
    }

    function fitToContent() {
        userMoved = false;
        if (!contentBounds || !contentBounds.isValid()) return;
        var options = {
            paddingTopLeft: L.point(26, Math.max(0, viewInsets.top)),
            paddingBottomRight: L.point(26, Math.max(0, viewInsets.bottom)),
            animate: false
        };
        if (routeCount > 0) {
            options.maxZoom = 15.25;
            map.fitBounds(contentBounds, options);
        } else {
            var southWest = contentBounds.getSouthWest();
            var northEast = contentBounds.getNorthEast();
            if (Math.abs(southWest.lat - northEast.lat) < 0.00001 &&
                Math.abs(southWest.lng - northEast.lng) < 0.00001) {
                map.setView(contentBounds.getCenter(), 14.5, { animate: false });
            } else {
                options.maxZoom = 15.0;
                map.fitBounds(contentBounds, options);
            }
        }
        scheduleOverlayLayout();
    }

    function setContent(payload, fit) {
        basemap = payload.basemap === 'osm' ? 'osm' : 'amap';
        ensureBasemap(basemap);
        currentContent = payload;
        routesLayer.clearLayers();
        labelsLayer.clearLayers();
        hazardZoneLayer.clearLayers();
        hazardMarkerLayer.clearLayers();
        markersLayer.clearLayers();
        contentBounds = L.latLngBounds([]);
        routeCount = 0;

        var routes = Array.isArray(payload.routes) ? payload.routes : [];
        for (var i = 0; i < routes.length; i++) {
            var path = convertPath(routes[i].path);
            for (var j = 0; j < path.length; j++) contentBounds.extend(path[j]);
        }
        lastPayload = payload;
        lastPrepared = drawRoutes(payload);
        // Bounds must include origin/destination too; drawMarkers extends the
        // shared bounds object, so create it before drawing.
        drawMarkers(payload);
        drawHazardZones(payload);

        if (fit) {
            autoFit = true;
            // Let Leaflet use the freshly measured WebView size.
            window.requestAnimationFrame(function () {
                map.invalidateSize(false);
                fitToContent();
            });
        } else {
            autoFit = false;
            scheduleOverlayLayout();
        }
    }

    function setInsets(top, bottom) {
        viewInsets.top = Math.max(0, Number(top) || 0);
        viewInsets.bottom = Math.max(0, Number(bottom) || 0);
        if (autoFit && currentContent) {
            window.requestAnimationFrame(function () {
                map.invalidateSize(false);
                fitToContent();
            });
        }
    }

    function setVehicle(payload, follow) {
        if (!payload || typeof payload.lat !== 'number' || typeof payload.lng !== 'number' || payload.visible === false) {
            if (vehicleMarker) {
                vehicleLayer.removeLayer(vehicleMarker);
                vehicleMarker = null;
            }
            if (vehicleAccuracyCircle) {
                vehicleLayer.removeLayer(vehicleAccuracyCircle);
                vehicleAccuracyCircle = null;
            }
            vehicleLatLng = null;
            lastFollow = !!follow;
            return;
        }
        var display = toDisplayLatLng(payload.lat, payload.lng);
        vehicleLatLng = display;

        var accuracy = Number(payload.accuracy || 0);
        if (accuracy > 0 && accuracy < 220) {
            if (!vehicleAccuracyCircle) {
                vehicleAccuracyCircle = L.circle(display, {
                    radius: accuracy,
                    color: '#1668F2',
                    weight: 1,
                    opacity: 0.28,
                    fillColor: '#1668F2',
                    fillOpacity: 0.08,
                    interactive: false
                }).addTo(vehicleLayer);
            } else {
                vehicleAccuracyCircle.setLatLng(display);
                vehicleAccuracyCircle.setRadius(accuracy);
            }
        } else if (vehicleAccuracyCircle) {
            vehicleLayer.removeLayer(vehicleAccuracyCircle);
            vehicleAccuracyCircle = null;
        }

        var heading = Number(payload.heading || 0);
        if (!isFinite(heading)) heading = 0;
        if (!vehicleMarker) {
            var icon = L.divIcon({
                className: 'vehicle-icon-wrap',
                html: '<div class="vehicle-marker">' +
                    '<svg width="24" height="24" viewBox="0 0 24 24" style="transform:rotate(' + heading + 'deg)">' +
                    '<path d="M12 2.2L19.3 21l-7.3-4.3L4.7 21 12 2.2z" fill="#FFFFFF"/>' +
                    '</svg></div>',
                iconSize: [40, 40],
                iconAnchor: [20, 20]
            });
            vehicleMarker = L.marker(display, {
                icon: icon,
                interactive: false,
                keyboard: false,
                zIndexOffset: 1200
            }).addTo(vehicleLayer);
        } else {
            // Reuse the DOM marker on every GPS fix instead of rebuilding the
            // whole vehicle layer; rebuilding was needlessly expensive while
            // the user was panning or scrolling the route list.
            vehicleMarker.setLatLng(display);
            var element = vehicleMarker.getElement();
            var svg = element ? element.querySelector('svg') : null;
            if (svg) svg.style.transform = 'rotate(' + heading + 'deg)';
        }

        if (!lastFollow && follow) {
            userMoved = false;
            autoFit = false;
        }
        lastFollow = !!follow;
        if (follow && !userMoved) {
            if (map.getZoom() < 15.25) {
                map.setView(display, 16.25, { animate: false });
            } else {
                map.panTo(display, { animate: false });
            }
        }
    }

    function centerVehicle() {
        if (vehicleLatLng) {
            userMoved = false;
            lastFollow = true;
            autoFit = false;
            map.setView(vehicleLatLng, Math.max(map.getZoom(), 16.0), { animate: false });
        } else {
            fitToContent();
        }
    }

    function zoomBy(delta) {
        autoFit = false;
        map.setZoom(map.getZoom() + delta, { animate: false });
    }

    map.on('dragstart', function () {
        userMoved = true;
        autoFit = false;
    });

    map.on('click', function (event) {
        if (!currentContent) return;
        var c = toCanonical(event.latlng.lat, event.latlng.lng);
        bridge.onMapClick(c[0], c[1]);
    });

    window.addEventListener('resize', function () {
        map.invalidateSize(false);
    });

    window.FFMap = {
        setContent: setContent,
        setVehicle: setVehicle,
        centerVehicle: centerVehicle,
        zoomBy: zoomBy,
        setInsets: setInsets,
        fitRoutes: function () {
            autoFit = true;
            fitToContent();
        },
        setPickMode: function (enabled) {
            pickMode = !!enabled;
            document.getElementById('map').style.cursor = pickMode ? 'crosshair' : '';
        }
    };

    ensureBasemap('amap');
    // Map is ready for queued content from the Android bridge.
    window.setTimeout(function () {
        map.invalidateSize(false);
        try {
            bridge.onReady();
        } catch (e) {
            // In a desktop browser preview the bridge is a no-op.
        }
    }, 0);
})();
