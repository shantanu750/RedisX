
package com.shantanu.redis.protocol;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class RespParserTest {

    private final RespParser parser = new RespParser();

    @Test
    void parsesSetRequest() throws Exception {

        String wire =
            "*3\r\n" +
            "$3\r\nSET\r\n" +
            "$4\r\nname\r\n" +
            "$8\r\nShantanu\r\n";

        assertArrayEquals(
            new String[]{"SET", "name", "Shantanu"},
            parser.parse(input(wire))
        );
    }

    @Test
    void readsUtf8BulkStringByByteLength() throws Exception {

        byte[] value = "café".getBytes(StandardCharsets.UTF_8);

        byte[] prefix =
            "*2\r\n$3\r\nSET\r\n$5\r\n".getBytes(StandardCharsets.UTF_8);

        byte[] suffix = "\r\n".getBytes(StandardCharsets.UTF_8);

        byte[] wire = new byte[
            prefix.length + value.length + suffix.length
        ];

        System.arraycopy(prefix, 0, wire, 0, prefix.length);
        System.arraycopy(value, 0, wire, prefix.length, value.length);
        System.arraycopy(
            suffix,
            0,
            wire,
            prefix.length + value.length,
            suffix.length
        );

        assertEquals(
            "café",
            parser.parse(new ByteArrayInputStream(wire))[1]
        );
    }

    @Test
    void rejectsNonArrayRequest() {

        assertThrows(
            IOException.class,
            () -> parser.parse(input("PING\r\n"))
        );
    }

    @Test
    void rejectsIncompleteBulkString() {

        String wire =
            "*2\r\n" +
            "$3\r\nSET\r\n" +
            "$4\r\nabc";

        assertThrows(
            IOException.class,
            () -> parser.parse(input(wire))
        );
    }

    @Test
    void rejectsInvalidBulkStringTerminator() {

        String wire =
            "*1\r\n" +
            "$3\r\nGETxx";

        assertThrows(
            IOException.class,
            () -> parser.parse(input(wire))
        );
    }

    @Test
    void rejectsArrayWithZeroElements() {

        assertThrows(
            IOException.class,
            () -> parser.parse(input("*0\r\n"))
        );
    }

    @Test
    void rejectsArrayAboveElementLimit() {

        assertThrows(
            IOException.class,
            () -> parser.parse(input("*1025\r\n"))
        );
    }

    @Test
    void rejectsAggregateRequestAboveLimit() throws Exception {

        int bulkSize = 16 * 1024 * 1024;

        ByteArrayOutputStream header = new ByteArrayOutputStream();

        header.write(
            ("*2\r\n$" + bulkSize + "\r\n")
                .getBytes(StandardCharsets.UTF_8)
        );

        InputStream firstPayload = new ByteArrayInputStream(
            new byte[bulkSize]
        );

        InputStream firstTerminator = input("\r\n");

        InputStream secondHeader = input(
            "$" + bulkSize + "\r\n"
        );

        InputStream secondPayload = new ByteArrayInputStream(
            new byte[bulkSize]
        );

        InputStream wire = new java.io.SequenceInputStream(
            java.util.Collections.enumeration(
                java.util.List.of(
                    new ByteArrayInputStream(header.toByteArray()),
                    firstPayload,
                    firstTerminator,
                    secondHeader,
                    secondPayload
                )
            )
        );

        IOException exception = assertThrows(
            IOException.class,
            () -> parser.parse(wire)
        );

        assertTrue(
            exception.getMessage().contains("maximum size")
        );
    }

    private ByteArrayInputStream input(String value) {

        return new ByteArrayInputStream(
            value.getBytes(StandardCharsets.UTF_8)
        );
    }

@Test
void acceptsLineAtMaximumLength() {

    String wire = "*" + "0".repeat(64 * 1024 - 1) + "\r\n";

    IOException exception = assertThrows(
        IOException.class,
        () -> parser.parse(input(wire))
    );

    assertTrue(
        exception.getMessage().contains("array length out of range")
    );
}

@Test
void rejectsLineAboveMaximumLength() {

    String wire = "*" + "0".repeat(64 * 1024) + "\r\n";

    IOException exception = assertThrows(
        IOException.class,
        () -> parser.parse(input(wire))
    );

    assertTrue(
        exception.getMessage().contains("line too long")
    );
}

@Test
void parsesMultipleRequestsFromSameConnection() throws Exception {

    String wire =
        "*1\r\n$4\r\nPING\r\n" +
        "*2\r\n$3\r\nGET\r\n$4\r\nname\r\n";

    ByteArrayInputStream stream = input(wire);

    assertArrayEquals(
        new String[]{"PING"},
        parser.parse(stream)
    );

    assertArrayEquals(
        new String[]{"GET", "name"},
        parser.parse(stream)
    );

    assertNull(parser.parse(stream));
}

@Test
void returnsNullWhenConnectionIsAlreadyAtEof() throws Exception {
    assertNull(parser.parse(input("")));
}

@Test
void rejectsIncompleteArrayHeader() {

    assertThrows(
        IOException.class,
        () -> parser.parse(input("*3"))
    );
}

@Test
void rejectsInvalidArrayLength() {

    assertThrows(
        IOException.class,
        () -> parser.parse(input("*abc\r\n"))
    );
}

@Test
void rejectsNegativeBulkLength() {

    assertThrows(
        IOException.class,
        () -> parser.parse(input("*1\r\n$-1\r\n"))
    );
}

@Test
void rejectsBulkStringAboveMaximumSize() {

    assertThrows(
        IOException.class,
        () -> parser.parse(input("*1\r\n$16777217\r\n"))
    );
}

}
