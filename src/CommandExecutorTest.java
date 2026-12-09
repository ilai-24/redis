import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests the whole chain: a raw line goes through the real parser, the real
 * executor and a real storage engine, exactly as the server will use them.
 */
class CommandExecutorTest {

    private final CommandParser parser = new CommandParser();
    private final CommandExecutor executor = new CommandExecutor(new StorageEngine());

    /** Runs one raw line through parser and executor and returns the reply. */
    private String run(String line) {
        return executor.execute(parser.parse(line));
    }

    @Test
    void setReturnsOk() {
        assertEquals("OK", run("SET name Ilai"));
    }

    @Test
    void getReturnsWhatSetStored() {
        run("SET name Ilai");
        assertEquals("Ilai", run("GET name"));
    }

    @Test
    void getOfMissingKeyReturnsNil() {
        assertEquals("(nil)", run("GET name"));
    }

    @Test
    void setOverwritesAnExistingValue() {
        run("SET name Ilai");
        run("SET name Amir");
        assertEquals("Amir", run("GET name"));
    }

    @Test
    void valueWithSpacesIsStoredExactly() {
        run("SET name Ilai   Cohen");
        assertEquals("Ilai   Cohen", run("GET name"));
    }

    @Test
    void delOfExistingKeyReturnsOneAndRemovesIt() {
        run("SET name Ilai");
        assertEquals("1", run("DEL name"));
        assertEquals("(nil)", run("GET name"));
    }

    @Test
    void delOfMissingKeyReturnsZero() {
        assertEquals("0", run("DEL name"));
    }

    @Test
    void delTwiceReturnsZeroTheSecondTime() {
        run("SET name Ilai");
        assertEquals("1", run("DEL name"));
        assertEquals("0", run("DEL name"));
    }

    @Test
    void commandNamesAreCaseInsensitiveButKeysAreNot() {
        run("set Name Ilai");
        assertEquals("(nil)", run("get name"));
        assertEquals("Ilai", run("gEt Name"));
    }

    @Test
    void invalidInputStillSurfacesAsCommandException() {
        assertThrows(CommandException.class, () -> run("GET"));
        assertThrows(CommandException.class, () -> run("FLUSHALL"));
    }

    @Test
    void commandWithoutAHandlerIsAnIllegalState() {
        Command unhandled = new Command("FLUSHALL", List.of());
        assertThrows(IllegalStateException.class, () -> executor.execute(unhandled));
    }

    @Test
    void pingReturnsPong() {
        assertEquals("PONG", run("PING"));
    }

    @Test
    void pingWithAMessageReturnsTheMessage() {
        assertEquals("hello", run("PING hello"));
    }

    @Test
    void pingDoesNotLookTheMessageUpInTheStorage() {
        run("SET hello world");
        assertEquals("hello", run("PING hello"));
    }

    @Test
    void incrCountsUpFromZero() {
        assertEquals("1", run("INCR counter"));
        assertEquals("2", run("INCR counter"));
        assertEquals("3", run("INCR counter"));
        assertEquals("3", run("GET counter"));
    }

    @Test
    void incrWorksOnAValueStoredWithSet() {
        run("SET counter 41");
        assertEquals("42", run("INCR counter"));
    }

    @Test
    void incrOnANonNumericValueIsAnErrorAndKeepsTheValue() {
        run("SET name Ilai");
        CommandException e = assertThrows(CommandException.class, () -> run("INCR name"));
        assertEquals("value is not an integer or out of range", e.getMessage());
        assertEquals("Ilai", run("GET name"));
    }

    @Test
    void incrAtTheLargestNumberIsAnOverflowError() {
        run("SET counter 9223372036854775807");
        CommandException e = assertThrows(CommandException.class, () -> run("INCR counter"));
        assertEquals("increment or decrement would overflow", e.getMessage());
    }

    @Test
    void incrStartsAgainFromZeroAfterDel() {
        run("INCR counter");
        assertEquals("1", run("DEL counter"));
        assertEquals("1", run("INCR counter"));
    }

    @Test
    void constructorRejectsNullStorage() {
        assertThrows(NullPointerException.class, () -> new CommandExecutor(null));
    }
}
