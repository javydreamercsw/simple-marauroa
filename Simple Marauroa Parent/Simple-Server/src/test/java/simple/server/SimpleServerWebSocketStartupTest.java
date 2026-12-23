package simple.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

public class SimpleServerWebSocketStartupTest {
    @Test(timeout = 45000)
    public void configuredStartServerExposesHttpAndWebSocket() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "simple-web-startup-");
        Path log = directory.resolve("server.log");
        int port;
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        Process process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                SimpleServerWebSocketTestApplication.class.getName(), directory.toString(), Integer.toString(port))
                .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        URI httpUri = URI.create("http://127.0.0.1:" + port);
        try {
            awaitStartup(process, log);
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            try {
                HttpResponse<String> response = client.send(
                        HttpRequest.newBuilder(httpUri.resolve("/missing-web-startup-probe.js")).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals("Simple should start its configured HTTP endpoint", 404, response.statusCode());
            } catch (IOException e) {
                fail("Simple should start HTTP when http_port is configured: " + e);
            }
            CountDownLatch opened = new CountDownLatch(1);
            WebSocket.Listener listener = new WebSocket.Listener() {
                @Override
                public void onOpen(WebSocket webSocket) {
                    opened.countDown();
                    webSocket.request(1);
                }

                @Override
                public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                    return null;
                }
            };
            WebSocket socket = client.newWebSocketBuilder().header("Origin", httpUri.toString())
                    .buildAsync(URI.create("ws://127.0.0.1:" + port + "/ws/"), listener)
                    .get(10, TimeUnit.SECONDS);
            assertTrue("Simple should accept a real WebSocket connection", opened.await(5, TimeUnit.SECONDS));
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "startup test complete").get(5, TimeUnit.SECONDS);
        } finally {
            Files.createFile(directory.resolve("shutdown-requested"));
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroy();
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            }
        }
        assertFalse("Test-owned server should terminate", process.isAlive());
        String output = Files.readString(log);
        assertTrue(output, output.contains("SIMPLE_WEB_TEST_SHUTDOWN_COMPLETE"));
        assertFalse(output, output.contains("Database is already closed"));
    }

    private static void awaitStartup(Process process, Path log) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            if (!process.isAlive()) {
                fail("Simple exited before startup completed:\n" + Files.readString(log));
            }
            if (Files.readString(log).contains("SIMPLE_WEB_TEST_STARTED")) {
                return;
            }
            Thread.sleep(50);
        }
        fail("Timed out waiting for Simple startup:\n" + Files.readString(log));
    }
}
