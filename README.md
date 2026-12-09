# Redis

A small in-memory key-value server written in Java, inspired by Redis. It speaks a simple **line-based text protocol** over TCP and supports five commands: `SET`, `GET`, `DEL`, `INCR` and `PING`.

It is a learning project, built to practice network programming, concurrency, layered design and testing. It does not speak the real Redis protocol (RESP) yet, so `redis-cli` cannot connect to it (see [Roadmap](#roadmap)).

## Features

- `SET`, `GET`, `DEL`, `INCR` and `PING` over TCP
- Many clients at the same time (one thread per client), all sharing one store
- Atomic `INCR`: clients that increment the same key at the same time never lose a count
- Input validation with clear `-ERR` messages; an invalid command gets an error and the connection stays open
- Protection against oversized lines (1 MiB limit)
- Unit tests for every layer, and integration tests that talk to the real server over sockets

## Quick start

Requires **Java 16 or newer**.

Compile (from the folder that contains the sources):

```
javac -d out Command.java CommandSpec.java CommandException.java CommandParser.java StorageEngine.java CommandExecutor.java LineTooLongException.java Server.java Client.java
```

Start the server (it listens on port 6380 by default, to avoid colliding with a real Redis). Stop it with Ctrl+C:

```
java -cp out Server
```

In another terminal, start the console client:

```
java -cp out Client
```

In IntelliJ, just run `Server.main` and then `Client.main`. Any TCP client also works, for example `telnet localhost 6380` or `ncat localhost 6380`.

To use another port, change `DEFAULT_PORT` in `Server` and `PORT` in `Client`.

### Example session

```
Connected to localhost:6380. Type 'quit' to leave.
> SET name Ilai Cohen
OK
> GET name
Ilai Cohen
> GET Name
(nil)
> DEL name
1
> DEL name
0
> INCR visits
1
> INCR visits
2
> PING
PONG
> PING hello
hello
> GET
-ERR wrong number of arguments for 'get' command
> FLUSHALL
-ERR unknown command 'FLUSHALL'
> quit
```

## Commands

| Command | Reply | Notes |
|---|---|---|
| `SET key value` | `OK` | Overwrites an existing value. The value is the rest of the line, so it may contain spaces. |
| `GET key` | the value, or `(nil)` | `(nil)` means the key does not exist. |
| `DEL key` | `1` or `0` | `1` if the key existed and was deleted, `0` if it did not exist. |
| `INCR key` | the new number | Adds 1 to a whole number. A missing key counts as 0, so the first `INCR` replies `1`. The increment is atomic. See the rules below. |
| `PING [message]` | `PONG`, or the message | Checks that the server is alive. If you give a one-word message, the server replies with that message. |

- Command names are case-insensitive (`set` is the same as `SET`). Keys and values are case-sensitive.
- A key is a single word without spaces.
- Spaces inside a value are kept exactly, but spaces at the start and at the end of the line are trimmed: `SET t    a   b   ` stores `a   b`.
- A value cannot be empty, and it cannot contain a line break (a carriage return or a line feed).
- `INCR` works on whole numbers in the signed 64-bit range (negative numbers are fine). Values such as `abc`, `1.5`, `+5`, `007` or a number beyond 64 bits are rejected with an error, and the stored value is left unchanged.

## Protocol

- One command per line. A line ends with `\n`; `\r\n` is accepted too.
- One reply line per command, ending with `\r\n`. Everything is UTF-8.
- A line that never ends (the connection drops in the middle of a command) is discarded, never executed.
- Errors start with `-ERR`:

| Reply | When |
|---|---|
| `-ERR unknown command 'X'` | The command name is not one of `GET`, `SET`, `DEL`, `INCR` or `PING`. The name is shown as it was typed. |
| `-ERR wrong number of arguments for 'get' command` | Wrong number of arguments, for example `GET` with no key, `SET` with no value, or `PING a b`. The command name in the message is in lower case. |
| `-ERR value is not an integer or out of range` | `INCR` on a value that is not a plain whole number in the 64-bit range (for example `abc`, `1.5`, `+5` or `007`). |
| `-ERR increment or decrement would overflow` | `INCR` on the largest 64-bit number. |
| `-ERR empty command` | A blank line. |
| `-ERR invalid character in command` | A carriage return or line feed inside the command. |
| `-ERR input too big` | The line has at most 1,048,576 characters, but is longer than 1 MiB once encoded as UTF-8 (possible with non-ASCII text). The connection stays open. |
| `-ERR Line exceeded maximum allowed length of 1048576 characters` | The line has more than 1,048,576 characters. The server sends this and closes the connection. |
| `-ERR internal error` | An unexpected bug in the server. It is also logged on the server. |

## Architecture

```
client --TCP--> Server --line--> CommandParser --Command--> CommandExecutor --> StorageEngine
                (thread per      (validates, using          (runs the           (ConcurrentHashMap)
                 client)          the CommandSpec table)     command)
```

| Class | Responsibility |
|---|---|
| `Server` | Accepts connections, runs each client on its own thread, reads lines with a length limit and writes the replies. |
| `CommandParser` | Turns a raw line into a `Command` and validates it against the table of supported commands. Throws `CommandException` for bad input. |
| `CommandSpec` | Describes one command: its name, the minimum and maximum number of arguments, and whether the last argument takes the rest of the line (used by `SET` for its value). |
| `Command` | A parsed command: an upper-case name and a list of arguments. |
| `CommandExecutor` | Runs a `Command` against the storage and returns the reply. |
| `StorageEngine` | The data itself, in a `ConcurrentHashMap`, so clients can use it at the same time. |
| `LineTooLongException` | Thrown by the server when a client sends a line over the limit. |
| `CommandException` | Thrown for any invalid command. The server turns its message into a `-ERR` reply. |
| `Client` | A small console client for trying the server. |

### Design notes

- **The parser only parses.** It knows the shape of each command, but not what the command does. The executor trusts that every `Command` it receives is valid.
- **Table-driven commands.** Adding a command means: add a line to the `COMMANDS` table in `CommandParser`, add a `case` in `CommandExecutor.execute`, and add tests.
- **The storage knows nothing about the protocol.** `StorageEngine.incr` throws ordinary Java exceptions (`NumberFormatException`, `ArithmeticException`), and `CommandExecutor` turns them into protocol errors.
- **Atomic `INCR`.** Reading, adding and storing a counter happens inside `ConcurrentHashMap.compute`, which is atomic for a key. A plain "get, add, put" would lose updates when clients increment the same key at the same time, and tests check exactly that.
- **Length limit while reading.** `BufferedReader.readLine()` would buffer an unlimited amount of data, so the server reads character by character and stops as soon as a line passes the limit (`CommandParser.MAX_INPUT_BYTES`, 1 MiB).
- **Testable server.** `Server` takes a port (0 means "any free port") and the maximum line length in its constructor, and has `start()` and `close()`. This lets tests start a fresh server on a free port.

## Tests

Tests use JUnit 5:

- `CommandParserTest`: parsing, argument counts, case rules, invalid characters and oversized input.
- `StorageEngineTest`: the storage operations, `INCR` edge cases, and 16 threads incrementing one counter at the same time.
- `CommandExecutorTest`: runs lines through the real parser, executor and storage.
- `ServerIntegrationTest`: starts a real server on a free port and talks to it over sockets. It covers every command, errors that keep the connection open, shared storage between clients, 20 clients working at the same time (including concurrent `INCR`), the line length limit (exactly at the limit and one character over), and lines that are never finished.

The integration tests use a free port chosen by the system, so they do not need the real server to be running.

In IntelliJ: add JUnit 5 to the project libraries, then right-click the source folder and choose **Run All Tests**.

## Known limitations

- **Not the real Redis protocol (RESP).** `redis-cli` and Redis client libraries cannot talk to this server.
- **`(nil)` cannot be told apart from a value.** If someone stores the text `(nil)`, `GET` returns the same text as for a missing key.
- **Memory only.** Data is lost when the server stops. There is no persistence and no expiry (TTL).
- **Only five commands.** `DEL` takes a single key, the `PING` message is a single word, and there is no `DECR`.
- **Limited values.** A value cannot be empty or contain line breaks, and it is trimmed at the end of the line. A whole command is limited to 1 MiB.
- **One thread per client**, with no limit on connections and no idle timeout.
- **No authentication and no encryption.**

## Roadmap

- **Speak RESP**, so that `redis-cli` works (next)
- More commands (`EXISTS`, `DECR`, `MSET`, ...) and key expiry
- Persistence (snapshots or an append-only log)
- A non-blocking server based on NIO and a single event loop, like the real Redis
- Connection limits and idle timeouts
