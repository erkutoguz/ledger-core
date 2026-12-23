package io.github.erkutoguz.ledgercore.ledger;

import io.github.erkutoguz.ledgercore.common.exception.InvalidArgumentException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatementCursorTest {

    @Test
    void encodeAndDecode_roundTrip_returnsSameCursor() {
        StatementCursor cursor = new StatementCursor(
                Instant.parse("2025-06-15T12:34:56.123456Z"),
                UUID.fromString("5a2d6aa8-e5da-49f1-97fb-4c4ff3c7931a")
        );

        assertThat(StatementCursor.decode(cursor.encode())).isEqualTo(cursor);
    }

    @Test
    void decode_blankOrNull_throwsInvalidArgument() {
        assertThatThrownBy(() -> StatementCursor.decode(null))
                .isInstanceOf(InvalidArgumentException.class);
        assertThatThrownBy(() -> StatementCursor.decode(" \t "))
                .isInstanceOf(InvalidArgumentException.class);
    }

    @Test
    void decode_invalidBase64_throwsInvalidArgument() {
        assertThatThrownBy(() -> StatementCursor.decode("%%%"))
                .isInstanceOf(InvalidArgumentException.class);
    }

    @Test
    void decode_wrongSeparatorCount_throwsInvalidArgument() {
        String encoded = encodeRaw("2025-06-15T12:34:56Z|first|extra");

        assertThatThrownBy(() -> StatementCursor.decode(encoded))
                .isInstanceOf(InvalidArgumentException.class);
    }

    @Test
    void decode_invalidInstantOrUuid_throwsInvalidArgument() {
        String invalidInstant = encodeRaw("not-an-instant|5a2d6aa8-e5da-49f1-97fb-4c4ff3c7931a");
        String invalidUuid = encodeRaw("2025-06-15T12:34:56Z|not-a-uuid");

        assertThatThrownBy(() -> StatementCursor.decode(invalidInstant))
                .isInstanceOf(InvalidArgumentException.class);
        assertThatThrownBy(() -> StatementCursor.decode(invalidUuid))
                .isInstanceOf(InvalidArgumentException.class);
    }

    private static String encodeRaw(String raw) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
