package by.ipprpo.musicservice;

import by.ipprpo.musicservice.config.ApplicationConfig;
import by.ipprpo.musicservice.model.Playlist;
import by.ipprpo.musicservice.model.Track;
import by.ipprpo.musicservice.model.User;
import by.ipprpo.musicservice.repository.InMemoryPlaylistRepository;
import by.ipprpo.musicservice.repository.PlaylistRepository;
import by.ipprpo.musicservice.service.DefaultTrackInfoProvider;
import by.ipprpo.musicservice.service.FailingTrackInfoProvider;
import by.ipprpo.musicservice.service.PlaylistService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public class Main {
    private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);
    private static final int DEFAULT_PORT = 8085;

    public static void main(String[] args) throws IOException {
        LOGGER.info("Music Service: starting application (Lab 9 - Reliability & Fault Handling)");

        ApplicationConfig config;
        try {
            config = ApplicationConfig.load();
        } catch (RuntimeException ex) {
            LOGGER.error("Application startup aborted due to configuration error: {}", ex.getMessage());
            System.err.println("[CONFIG ERROR] " + ex.getMessage());
            System.exit(1);
            return;
        }

        PrometheusMeterRegistry prometheusRegistry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        PlaylistRepository repository = new InMemoryPlaylistRepository();
        PlaylistService service = new PlaylistService(
                repository, prometheusRegistry, config, new DefaultTrackInfoProvider()
        );

        runDemoScenario(repository, service, config);
        simulateControlledFailures(repository, prometheusRegistry, config);

        if (args.length > 0 && "--once".equals(args[0])) {
            int trackCount = service.getPlaylist(1).getTracks().size();
            int demoSec = service.getDemoListenedSeconds();
            LOGGER.info(
                    "[SMOKE OK] env={}, tracksInPlaylist={}/{}, demoListenedSeconds={}/{}",
                    config.getEnvironment(),
                    trackCount,
                    config.getMaxTracksPerPlaylist(),
                    demoSec,
                    config.getDemoMaxListeningSeconds()
            );
            return;
        }

        int port = resolvePort();
        HttpServer server = startHttpServer(port, prometheusRegistry, service, config, repository);
        LOGGER.info("HTTP server started: http://localhost:{}/ (metrics: /metrics, config: /config)", port);

        runInteractiveLoop(server, service, repository, prometheusRegistry, config);
    }

    private static void runDemoScenario(
            PlaylistRepository repository,
            PlaylistService service,
            ApplicationConfig config) {
        User user = new User(1, "Дарья");
        Playlist playlist = new Playlist(1, "Любимые хиты", user);
        repository.save(playlist);

        Track[] candidates = {
                new Track(1, "Yesterday", "The Beatles", 125),
                new Track(2, "Bohemian Rhapsody", "Queen", 354),
                new Track(3, "Smells Like Teen Spirit", "Nirvana", 301),
                new Track(4, "Numb", "Linkin Park", 185)
        };

        LOGGER.info("=== Demo Scenario [env={}, maxTracks={}, demoLimit={} min ({} sec)] ===",
                config.getEnvironment(),
                config.getMaxTracksPerPlaylist(),
                config.getDemoMaxListeningMinutes(),
                config.getDemoMaxListeningSeconds());

        for (Track track : candidates) {
            try {
                service.addTrackToPlaylist(1, track);
            } catch (IllegalArgumentException ex) {
                LOGGER.warn("Track '{}' rejected by playlist limit: {}", track.getTitle(), ex.getMessage());
            }
        }

        for (Track track : service.getPlaylist(1).getTracks()) {
            try {
                service.playTrackInDemo(1, track.getId());
            } catch (IllegalStateException ex) {
                LOGGER.warn("Demo playback stopped at track '{}': {}", track.getTitle(), ex.getMessage());
                break;
            }
        }

        if (config.hasAccountSecret()) {
            service.updateUserAccountSettings(user, "Дарья (Pro)", "HIGH", config.getAccountSecretToken());
        } else {
            LOGGER.info("Account secret not set; skipping protected account settings update");
        }
    }

    private static void simulateControlledFailures(
            PlaylistRepository repository,
            PrometheusMeterRegistry registry,
            ApplicationConfig config) {
        PlaylistService failingProviderService = new PlaylistService(
                repository, registry, config, new FailingTrackInfoProvider()
        );
        try {
            failingProviderService.getTrackDetails(1, 1);
        } catch (IllegalStateException expected) {
            LOGGER.info("Controlled failure simulation handled: {}", expected.getMessage());
        }
    }

    private static int resolvePort() {
        String envPort = System.getenv("METRICS_PORT");
        if (envPort != null && !envPort.isBlank()) {
            try {
                return Integer.parseInt(envPort.trim());
            } catch (NumberFormatException ignored) {
                LOGGER.warn("Некорректный METRICS_PORT={}, используется порт {}", envPort, DEFAULT_PORT);
            }
        }
        return DEFAULT_PORT;
    }

    private static HttpServer startHttpServer(
            int port,
            PrometheusMeterRegistry registry,
            PlaylistService service,
            ApplicationConfig config,
            PlaylistRepository repository) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        AtomicInteger nextTrackId = new AtomicInteger(10);

        server.createContext("/metrics", exchange -> {
            String response = registry.scrape();
            sendResponse(exchange, 200, "text/plain; version=0.0.4; charset=utf-8", response);
        });

        server.createContext("/config", exchange -> {
            String body = "Environment: " + config.getEnvironment() + "\n"
                    + "App Name: " + config.getAppName() + "\n"
                    + "Logging Level: " + config.getLoggingLevel() + "\n"
                    + "Max Tracks Per Playlist: " + config.getMaxTracksPerPlaylist() + "\n"
                    + "Demo Max Listening Minutes: " + config.getDemoMaxListeningMinutes() + "\n"
                    + "Secret Configured: " + config.hasAccountSecret() + "\n";
            sendResponse(exchange, 200, "text/plain; charset=utf-8", body);
        });

        server.createContext("/play", exchange -> {
            Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
            int playlistId = parseInt(params.get("playlistId"), 1);
            int trackId = parseInt(params.get("trackId"), 1);
            try {
                Track played = service.playTrack(playlistId, trackId);
                sendResponse(exchange, 200, "text/plain; charset=utf-8",
                        "Playing: " + played.toString() + "\n");
            } catch (IllegalArgumentException ex) {
                sendResponse(exchange, 404, "text/plain; charset=utf-8", ex.getMessage() + "\n");
            }
        });

        server.createContext("/add", exchange -> {
            Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
            int playlistId = parseInt(params.get("playlistId"), 1);
            int trackId = parseInt(params.get("trackId"), nextTrackId.getAndIncrement());
            String title = params.getOrDefault("title", "Track #" + trackId);
            String artist = params.getOrDefault("artist", "Artist");
            int duration = parseInt(params.get("duration"), 180);
            try {
                service.addTrackToPlaylist(playlistId, new Track(trackId, title, artist, duration));
                sendResponse(exchange, 200, "text/plain; charset=utf-8",
                        "Added track: " + artist + " - " + title + "\n");
            } catch (IllegalArgumentException ex) {
                sendResponse(exchange, 400, "text/plain; charset=utf-8", ex.getMessage() + "\n");
            }
        });

        server.createContext("/simulate-failure", exchange -> {
            simulateControlledFailures(repository, registry, config);
            sendResponse(exchange, 200, "text/plain; charset=utf-8",
                    "Simulated TrackInfoProvider failure recorded in logs and metrics.\n");
        });

        server.createContext("/", exchange -> {
            String body = "Music Service (Lab 9 - Reliability & Fault Handling, env="
                    + config.getEnvironment() + ")\n"
                    + "Endpoints:\n"
                    + "  GET /config\n"
                    + "  GET /metrics\n"
                    + "  GET /play?playlistId=1&trackId=1\n"
                    + "  GET /play?playlistId=1&trackId=999  (unavailable track error)\n"
                    + "  GET /add?playlistId=1&title=Song&artist=Band&duration=180\n"
                    + "  GET /simulate-failure\n";
            sendResponse(exchange, 200, "text/plain; charset=utf-8", body);
        });

        server.start();
        return server;
    }

    private static void runInteractiveLoop(
            HttpServer server,
            PlaylistService service,
            PlaylistRepository repository,
            PrometheusMeterRegistry registry,
            ApplicationConfig config) {
        CountDownLatch shutdownLatch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            shutdownLatch.countDown();
        }));

        Thread consoleThread = new Thread(() -> {
            LOGGER.info("Console commands: play | error | fail | add | exit");
            try (Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8)) {
                int customId = 100;
                while (scanner.hasNextLine()) {
                    String cmd = scanner.nextLine().trim().toLowerCase();
                    if ("exit".equals(cmd) || "quit".equals(cmd)) {
                        shutdownLatch.countDown();
                        break;
                    } else if ("play".equals(cmd)) {
                        service.playTrack(1, 1);
                    } else if ("error".equals(cmd)) {
                        try {
                            service.playTrack(1, 999);
                        } catch (IllegalArgumentException ignored) {
                            // Ошибка уже залогирована и учтена в метриках.
                        }
                    } else if ("fail".equals(cmd)) {
                        simulateControlledFailures(repository, registry, config);
                    } else if ("add".equals(cmd)) {
                        int id = customId++;
                        try {
                            service.addTrackToPlaylist(1, new Track(id, "Song " + id, "Band", 200));
                        } catch (IllegalArgumentException ignored) {
                            // Ошибка лимита уже залогирована.
                        }
                    }
                }
            }
        });
        consoleThread.setDaemon(true);
        consoleThread.start();

        try {
            shutdownLatch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        server.stop(0);
        LOGGER.info("Application stopped.");
    }

    private static void sendResponse(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> result = new HashMap<>();
        if (query == null || query.isBlank()) {
            return result;
        }
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                result.put(key, val);
            }
        }
        return result;
    }

    private static int parseInt(String value, int defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }
}
