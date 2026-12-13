package ma.casatransit.transport.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MapConfigurationController {
    record Configuration(String satelliteStyleUrl, String terrainUrl) {}
    private final Configuration configuration;

    MapConfigurationController(@Value("${app.map.maptiler-browser-key:}") String key) {
        configuration = key.matches("[A-Za-z0-9_-]+")
            ? new Configuration(
                "https://api.maptiler.com/maps/hybrid-v4/style.json?key=" + key,
                "https://api.maptiler.com/tiles/terrain-rgb-v2/tiles.json?key=" + key
            )
            : new Configuration(null, null);
    }

    @GetMapping("/api/v1/staff/map-config")
    Configuration configuration() { return configuration; }
}
