package com.rvi.application;

import com.rvi.domain.*;
import com.rvi.domain.exception.NDefMessageException;
import com.rvi.domain.exception.NDefValueException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NDefDecoderTest
{
    private final NDefEncoder encoder = new NDefEncoder();
    private final NDefDecoder decoder = new NDefDecoder();

    @Test
    void roundTripsAllContentTypesInOrderIncludingEscapingAndFolding()
    {
        final List<NDefContent> contents = List.of(
                new NDefUri("https://example.com/ä"), new NDefUri("http://example.com"),
                new NDefUri("mailto:hello@example.com"), new NDefUri("tel:+41791234567"),
                new NDefText("Grüezi 🌍".repeat(50), "de-CH"),
                new NDefContact("A;B,\\C\nD" + "ä".repeat(60), "Last;Name", "a@example.com", "+41 79 123 45 67", "https://example.com"),
                new NDefWifi("Gäste", WifiAuthentication.WPA2_PERSONAL, WifiEncryption.AES, "password123"),
                new NDefWifi("Guest", WifiAuthentication.OPEN, WifiEncryption.NONE, ""));
        final var result = decoder.decode(encoder.encode(contents));
        assertEquals(contents, result);
        assertThrows(UnsupportedOperationException.class, () -> result.clear());
    }

    @Test
    void decodesVcardPropertyNamesRegardlessOfCase()
    {
        final String contact = "begin:VCARD\r\nversion:4.0\r\nfn:First Last\r\nn:Last;First;;;\r\n"
                + "tel;value=Text:+41 79 123 45 67\r\nend:VCARD\r\n";

        assertEquals(List.of(new NDefContact("First", "Last", null, "+41 79 123 45 67", null)),
                decoder.decode(mime("text/vcard", contact.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void rejectsMisplacedVcardEnvelope()
    {
        final String contact = "BEGIN:VCARD\r\nFN:First Last\r\nVERSION:4.0\r\n"
                + "N:Last;First;;;\r\nEND:VCARD\r\n";

        assertThrows(NDefMessageException.class,
                () -> decoder.decode(mime("text/vcard", contact.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void roundTripsContactNamesWithNormalizedLineBreaks()
    {
        final NDefContact contact = new NDefContact("A\r\nB\rC", "Last", null, null, null);

        assertEquals("A\nB\nC", contact.firstName());
        assertEquals(List.of(contact), decoder.decode(encoder.encode(List.of(contact))));
    }

    @Test
    void extractsUrisFromMixedContent()
    {
        final var message = encoder.encode(List.of(new NDefText("Hello", "en"), new NDefUri("tel:+41")));
        assertEquals(List.of("tel:+41"), decoder.decodeURIs(message));
        assertTrue(decoder.decodeURIs(encoder.encode(List.of(new NDefText("Hello", "en")))).isEmpty());
    }

    @Test
    void decodesExternalUriPrefix()
    {
        final byte[] suffix = "example.com".getBytes(StandardCharsets.UTF_8);
        final byte[] record = ByteBuffer.allocate(suffix.length + 5)
                .put((byte) 0xD1).put((byte) 1).put((byte) (suffix.length + 1))
                .put((byte) 'U').put((byte) 2).put(suffix).array();
        assertEquals(List.of("https://www.example.com"), decoder.decodeURIs(new NDefMessage(record)));
    }

    @Test
    void rejectsMalformedMimePayloadsAndUnsupportedContactFields()
    {
        assertThrows(NDefMessageException.class, () -> decoder.decode(mime("application/vnd.wfa.wsc", new byte[] {1})));
        assertThrows(NDefMessageException.class, () -> decoder.decode(mime("application/vnd.wfa.wsc", new byte[] {0x10, 0x0E, 0, 2, 0})));
        assertThrows(NDefMessageException.class, () -> decoder.decode(mime("text/vcard", "not a card".getBytes(StandardCharsets.UTF_8))));
        final String external = "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Example\r\nN:Last;First;;;\r\nORG:Company\r\nEND:VCARD\r\n";
        assertThrows(NDefMessageException.class, () -> decoder.decode(mime("text/vcard", external.getBytes(StandardCharsets.UTF_8))));
        assertThrows(NullPointerException.class, () -> decoder.decode(null));
        assertThrows(NDefMessageException.class, () -> decoder.decode(mime("text/vcard", new byte[] {(byte) 0xFF})));
        assertTrue(decoder.decodeURIs(mime("text/vcard", new byte[] {(byte) 0xFF})).isEmpty());
    }

    @Test
    void rejectsUnpairedSurrogatesBeforeUriConversion()
    {
        final String invalid = "https://example.org/" + (char) 0xD800;
        assertThrows(NDefValueException.class, () -> new NDefUri(invalid));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "A\\q", "A\\", "A\rB"})
    void rejectsMalformedFormattedNames(final String formatted)
    {
        final String card = "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:" + formatted
                + "\r\nN:Last;First;;;\r\nEND:VCARD\r\n";
        final NDefMessage input = mime("text/vcard", card.getBytes(StandardCharsets.UTF_8));
        assertThrows(NDefMessageException.class, () -> decoder.decode(input));
    }

    @Test
    void retainsTheCauseOfAnInvalidUriPayload()
    {
        final NDefMessage invalid = new NDefMessage(new byte[] {(byte) 0xD1, 1, 2, 'U', 0, 'x'});
        final NDefMessageException failure = assertThrows(NDefMessageException.class, () -> decoder.decode(invalid));
        assertInstanceOf(NDefValueException.class, failure.getCause());
    }

    @ParameterizedTest
    @ValueSource(ints = {0x104A, 0x1026, 0x1020})
    void rejectsBadLengthsOfKnownWifiAttributes(final int type)
    {
        final NDefWifi guest = new NDefWifi("Guest", WifiAuthentication.OPEN, WifiEncryption.NONE, "");
        final byte[] bytes = encoder.encode(List.of(guest)).data();
        final int start = 3 + Byte.toUnsignedInt(bytes[1]);
        final ByteBuffer data = ByteBuffer.wrap(bytes);
        for (int index = start; index <= bytes.length - 4; index++)
        {
            if (Short.toUnsignedInt(data.getShort(index)) == type)
            {
                final int length = Short.toUnsignedInt(data.getShort(index + 2));
                final byte[] shorter = new byte[bytes.length - 1];
                System.arraycopy(bytes, 0, shorter, 0, index + 4);
                System.arraycopy(bytes, index + 5, shorter, index + 4, bytes.length - index - 5);
                shorter[2]--;
                shorter[index + 3] = (byte) (length - 1);
                if (type != 0x104A)
                {
                    shorter[start + 8]--;
                }
                final NDefMessage invalid = new NDefMessage(shorter);
                assertThrows(NDefMessageException.class, () -> decoder.decode(invalid));
                return;
            }
        }
        fail("Missing attribute in test fixture");
    }

    private NDefMessage mime(final String type, final byte[] payload)
    {
        final byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        return new NDefMessage(ByteBuffer.allocate(3 + name.length + payload.length)
                .put((byte) 0xD2).put((byte) name.length).put((byte) payload.length).put(name).put(payload).array());
    }
}
