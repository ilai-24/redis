import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class CommandParserTest {

    private final CommandParser parser = new CommandParser();

    private CommandException rejected(String input) {
        return assertThrows(CommandException.class, () -> parser.parse(input));
    }

    // ---- valid commands ----

    @Test
    void parsesGet() {
        assertEquals(new Command("GET", List.of("name")), parser.parse("GET name"));
    }

    @Test
    void parsesSet() {
        assertEquals(new Command("SET", List.of("name", "Ilai")), parser.parse("SET name Ilai"));
    }

    @Test
    void parsesDel() {
        assertEquals(new Command("DEL", List.of("name")), parser.parse("DEL name"));
    }

    @Test
    void commandNameIsCaseInsensitive() {
        assertEquals("GET", parser.parse("gEt name").name());
    }

    @Test
    void keysAndValuesAreCaseSensitive() {
        assertEquals(List.of("Name", "ILAI"), parser.parse("set Name ILAI").args());
    }

    @Test
    void setValueMayContainSpaces() {
        assertEquals(List.of("name", "Ilai Cohen"), parser.parse("SET name Ilai Cohen").args());
    }

    @Test
    void extraWhitespaceAroundTokensIsIgnoredButInnerValueSpacesAreKept() {
        assertEquals(List.of("k", "a   b"), parser.parse("  SET   k    a   b  ").args());
    }

    @Test
    void trailingLineEndingsAreIgnored() {
        assertEquals(new Command("GET", List.of("name")), parser.parse("GET name\r\n"));
    }

    // ---- INCR and PING ----

    @Test
    void parsesIncr() {
        assertEquals(new Command("INCR", List.of("counter")), parser.parse("incr counter"));
    }

    @Test
    void parsesPingWithNoArguments() {
        assertEquals(new Command("PING", List.of()), parser.parse("PING"));
        assertEquals(new Command("PING", List.of()), parser.parse("  ping  "));
    }

    @Test
    void incrRequiresExactlyOneArgument() {
        assertEquals("wrong number of arguments for 'incr' command", rejected("INCR").getMessage());
        assertEquals("wrong number of arguments for 'incr' command", rejected("INCR a b").getMessage());
    }

    @Test
    void pingTakesAnOptionalMessage() {
        assertEquals(new Command("PING", List.of("hello")), parser.parse("PING hello"));
    }

    @Test
    void pingMessageKeepsItsCase() {
        assertEquals(List.of("Hello"), parser.parse("ping Hello").args());
    }

    @Test
    void pingTakesAtMostOneArgument() {
        assertEquals("wrong number of arguments for 'ping' command", rejected("PING hello world").getMessage());
    }

    // ---- invalid characters ----

    @Test
    void carriageReturnInsideACommandIsRejected() {
        assertEquals("invalid character in command", rejected("SET k a\rb").getMessage());
    }

    @Test
    void lineFeedInsideACommandIsRejected() {
        assertEquals("invalid character in command", rejected("SET k a\nb").getMessage());
    }

    // ---- wrong number of arguments ----

    @Test
    void getRequiresExactlyOneArgument() {
        assertEquals("wrong number of arguments for 'get' command", rejected("GET").getMessage());
        assertEquals("wrong number of arguments for 'get' command", rejected("GET a b").getMessage());
    }

    @Test
    void delRequiresExactlyOneArgument() {
        assertEquals("wrong number of arguments for 'del' command", rejected("DEL").getMessage());
        assertEquals("wrong number of arguments for 'del' command", rejected("DEL a b").getMessage());
    }

    @Test
    void setRequiresKeyAndValue() {
        assertEquals("wrong number of arguments for 'set' command", rejected("SET").getMessage());
        assertEquals("wrong number of arguments for 'set' command", rejected("SET k").getMessage());
    }

    // ---- unknown / empty / null / too big ----

    @Test
    void unknownCommandIsRejectedWithItsOriginalSpelling() {
        assertEquals("unknown command 'Flushall'", rejected("Flushall").getMessage());
    }

    @Test
    void emptyAndBlankInputIsRejected() {
        assertEquals("empty command", rejected("").getMessage());
        assertEquals("empty command", rejected("   \t ").getMessage());
    }

    @Test
    void nullInputIsRejected() {
        assertEquals("input cannot be null", rejected(null).getMessage());
    }

    @Test
    void tooBigInputIsRejected() {
        String huge = "x".repeat(CommandParser.MAX_INPUT_BYTES + 1);
        assertEquals("input too big", rejected(huge).getMessage());
    }
}
