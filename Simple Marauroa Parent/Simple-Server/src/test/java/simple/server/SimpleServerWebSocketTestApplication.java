package simple.server;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class SimpleServerWebSocketTestApplication {
    private SimpleServerWebSocketTestApplication() {
    }

    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args[0]);
        String httpPort = args[1];
        Path shutdown = directory.resolve("shutdown-requested");
        new DefaultINIGenerator().generateDefault();
        Properties properties = new Properties();
        try (var input = Files.newInputStream(directory.resolve("server.ini"))) {
            properties.load(input);
        }
        properties.setProperty("jdbc_url", "jdbc:h2:mem:simple-web-startup-test");
        properties.setProperty("tcp_port", "0");
        properties.setProperty("http_host", "127.0.0.1");
        properties.setProperty("http_port", httpPort);
        properties.setProperty("http_origin", "http://127.0.0.1:" + httpPort);
        try (var output = Files.newOutputStream(directory.resolve("server.ini"))) {
            properties.store(output, "Disposable Simple web startup test");
        }
        new SimpleServer().setStartCLI(false);
        SimpleServer.main(new String[] {"server.ini"});
        System.out.println("SIMPLE_WEB_TEST_STARTED");
        while (!Files.exists(shutdown)) {
            Thread.sleep(50);
        }
        SimpleServer.server.finish();
        System.out.println("SIMPLE_WEB_TEST_SHUTDOWN_COMPLETE");
        System.exit(0);
    }
}
