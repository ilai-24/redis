import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests the real server over real sockets: each test starts a server on a free
 * port and talks to it exactly like an outside client would.
 */
class ServerIntegrationTest {

    /** The maximum line length used by the tests that need a small limit. */
    private static final int LIMIT = 50;

    private Server server;

    @BeforeEach
    void startServer() throws IOException {
        server = new Server(0); // 0 = any free port, so tests never collide with each other
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.close();
    }

    /** A tiny client for the tests. Every read gives up after 5 seconds instead of hanging. */
    private static class TestClient implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader in;
        private final PrintWriter out;

        TestClient(int port) throws IOException {
            socket = new Socket("localhost", port);
            socket.setSoTimeout(5000);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        /** Sends text exactly as given (the caller adds any line ending). */
        void sendRaw(String text) {
            out.print(text);
            out.flush();
        }

        /** Sends one line and returns the one-line reply. */
        String send(String line) throws IOException {
            sendRaw(line + "\n");
            return in.readLine();
        }

        String readLine() throws IOException {
            return in.readLine();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    private TestClient connect() throws IOException {
        return new TestClient(server.getPort());
    }

    // ---- commands over the wire ----

    @Test
    void setThenGet() throws Exception {
        try (TestClient c = connect()) {
            assertEquals("OK", c.send("SET name Ilai"));
            assertEquals("Ilai", c.send("GET name"));
        }
    }

    @Test
    void getOfMissingKeyReturnsNil() throws Exception {
        try (TestClient c = connect()) {
            assertEquals("(nil)", c.send("GET missing"));
        }
    }

    @Test
    void valueWithSpacesComesBackExactly() throws Exception {
        try (TestClient c = connect()) {
            c.send("SET name Ilai   Cohen");
            assertEquals("Ilai   Cohen", c.send("GET name"));
        }
    }

    @Test
    void delReturnsOneThenZero() throws Exception {
        try (TestClient c = connect()) {
            c.send("SET name Ilai");
            assertEquals("1", c.send("DEL name"));
            assertEquals("0", c.send("DEL name"));
        }
    }

    @Test
    void windowsLineEndingsAreAccepted() throws Exception {
        try (TestClient c = connect()) {
            c.sendRaw("SET name Ilai\r\n");
            assertEquals("OK", c.readLine());
            c.sendRaw("GET name\r\n");
            assertEquals("Ilai", c.readLine());
        }
    }

    @Test
    void pingReturnsPong() throws Exception {
        try (TestClient c = connect()) {
            assertEquals("PONG", c.send("PING"));
        }
    }

    @Test
    void pingWithAMessageEchoesItAndTwoWordsAreAnError() throws Exception {
        try (TestClient c = connect()) {
            assertEquals("hello", c.send("PING hello"));
            assertEquals("-ERR wrong number of arguments for 'ping' command", c.send("PING hello world"));
            assertEquals("PONG", c.send("PING")); // the connection is still usable
        }
    }

    @Test
    void incrCountsUpAndTheCounterIsSharedBetweenClients() throws Exception {
        try (TestClient first = connect(); TestClient second = connect()) {
            assertEquals("1", first.send("INCR visits"));
            assertEquals("2", second.send("INCR visits"));
            assertEquals("2", first.send("GET visits"));
        }
    }

    // ---- errors keep the connection open ----

    @Test
    void incrOnANonNumericValueGetsAnErrorAndTheConnectionStaysOpen() throws Exception {
        try (TestClient c = connect()) {
            c.send("SET name Ilai");
            assertEquals("-ERR value is not an integer or out of range", c.send("INCR name"));
            assertEquals("Ilai", c.send("GET name"));
        }
    }

    @Test
    void invalidCommandGetsAnErrorAndTheConnectionStaysOpen() throws Exception {
        try (TestClient c = connect()) {
            assertEquals("-ERR wrong number of arguments for 'get' command", c.send("GET"));
            assertEquals("-ERR unknown command 'FLUSHALL'", c.send("FLUSHALL"));
            assertEquals("-ERR empty command", c.send(""));
            assertEquals("OK", c.send("SET name Ilai")); // still usable afterwards
        }
    }

    @Test
    void carriageReturnInsideAValueIsRejectedAndTheRepliesStayInSync() throws Exception {
        try (TestClient c = connect()) {
            c.sendRaw("SET k a\rb\n");
            assertEquals("-ERR invalid character in command", c.readLine());
            assertEquals("(nil)", c.send("GET k")); // the next reply belongs to the next command
        }
    }

    // ---- several clients ----

    @Test
    void clientsShareTheSameStorage() throws Exception {
        try (TestClient first = connect(); TestClient second = connect()) {
            first.send("SET name Ilai");
            assertEquals("Ilai", second.send("GET name"));
            assertEquals("1", second.send("DEL name"));
            assertEquals("(nil)", first.send("GET name"));
        }
    }

    @Test
    void manyClientsCanWorkAtTheSameTime() throws Exception {
        int clients = 20;
        int opsPerClient = 50;
        ExecutorService workers = Executors.newFixedThreadPool(clients);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < clients; i++) {
                final int id = i;
                results.add(workers.submit(() -> {
                    try (TestClient c = connect()) {
                        for (int j = 0; j < opsPerClient; j++) {
                            String key = "k" + id + "_" + j;
                            if (!"OK".equals(c.send("SET " + key + " v" + j))) {
                                return false;
                            }
                            if (!("v" + j).equals(c.send("GET " + key))) {
                                return false;
                            }
                        }
                        return true;
                    }
                }));
            }
            for (Future<Boolean> result : results) {
                assertTrue(result.get(30, TimeUnit.SECONDS));
            }
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void incrsFromManyClientsAtTheSameTimeAreAllCounted() throws Exception {
        int clients = 20;
        int incrsPerClient = 50;
        ExecutorService workers = Executors.newFixedThreadPool(clients);
        try {
            List<Future<?>> done = new ArrayList<>();
            for (int i = 0; i < clients; i++) {
                done.add(workers.submit(() -> {
                    try (TestClient c = connect()) {
                        for (int j = 0; j < incrsPerClient; j++) {
                            c.send("INCR counter");
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : done) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
        }
        try (TestClient c = connect()) {
            assertEquals(String.valueOf(clients * incrsPerClient), c.send("GET counter"));
        }
    }

    // ---- the line length limit ----

    @Test
    void lineExactlyAtTheLimitIsAccepted() throws Exception {
        try (Server small = new Server(0, LIMIT)) {
            small.start();
            try (TestClient c = new TestClient(small.getPort())) {
                String line = "SET k " + "x".repeat(LIMIT - 6);
                assertEquals(LIMIT, line.length());
                assertEquals("OK", c.send(line));
            }
        }
    }

    @Test
    void lineOneCharacterOverTheLimitIsRejectedAndTheClientIsDisconnected() throws Exception {
        try (Server small = new Server(0, LIMIT)) {
            small.start();
            try (TestClient c = new TestClient(small.getPort())) {
                String line = "SET k " + "x".repeat(LIMIT - 5);
                assertEquals(LIMIT + 1, line.length());
                String reply = c.send(line);
                assertTrue(reply.startsWith("-ERR"));
                assertNull(c.readLine()); // the server closed the connection
            }
        }
    }

    @Test
    void serverKeepsWorkingAfterAClientSendsATooLongLine() throws Exception {
        try (Server small = new Server(0, LIMIT)) {
            small.start();
            try (TestClient bad = new TestClient(small.getPort())) {
                bad.send("x".repeat(LIMIT * 2));
            }
            try (TestClient good = new TestClient(small.getPort())) {
                assertEquals("OK", good.send("SET k v"));
            }
        }
    }

    // ---- connection problems ----

    @Test
    void unfinishedLineIsNotExecutedWhenTheClientDisconnects() throws Exception {
        try (TestClient dropped = connect()) {
            dropped.sendRaw("SET name Il"); // the connection dies before the line is finished
        }
        Thread.sleep(300); // give the server time to notice the disconnect

        try (TestClient c = connect()) {
            assertEquals("(nil)", c.send("GET name")); // no half-written value was stored
        }
    }
}
