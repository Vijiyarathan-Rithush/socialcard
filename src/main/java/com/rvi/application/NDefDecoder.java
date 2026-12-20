package com.rvi.application;

import com.rvi.domain.NDefContent;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.NDefText;
import com.rvi.domain.NDefUri;
import com.rvi.domain.exception.NDefMessageException;
import com.rvi.domain.exception.NDefValueException;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Decodes supported NDEF records into typed Java values.
 *
 * Use {@link #decode(NDefMessage)} for all supported values or {@link #decodeURIs(NDefMessage)} for links. Unsupported payload formats may be rejected.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * final NDefMessage message = new NDefEncoder().encodeURI("https://example.org");
 * final List<NDefContent> values = new NDefDecoder().decode(message);
 * }</pre>
 */
public final class NDefDecoder
{
    private static final List<String> URI_PREFIXES = List.of(
            "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
            "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://",
            "ftp://", "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:",
            "sip:", "sips:", "tftp:", "btspp://", "btl2cap://", "btgoep://", "tcpobex://",
            "irdaobex://", "file://", "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:",
            "urn:epc:raw:", "urn:epc:", "urn:nfc:");

    /** Creates a stateless decoder that can be shared between threads. */
    public NDefDecoder()
    {
    }

    /**
     * Decodes supported records in their original order.
     *
     * @param message the validated NDEF message
     * @return an immutable list of the ordered typed content values
     * @throws NDefMessageException if a payload cannot be decoded
     * @throws NullPointerException if the message is null
     */
    public List<NDefContent> decode(final NDefMessage message)
    {
        return decode(message, false);
    }

    private List<NDefContent> decode(final NDefMessage message, final boolean urisOnly)
    {
        Objects.requireNonNull(message, "NDEF message is missing");
        final ByteBuffer input = ByteBuffer.wrap(message.data());
        final List<NDefContent> contents = new ArrayList<>();
        try
        {
            while (input.hasRemaining())
            {
                final int header = Byte.toUnsignedInt(input.get());
                final int typeLength = Byte.toUnsignedInt(input.get());
                final int length;

                if ((header & 0x10) != 0)
                {
                    length = Byte.toUnsignedInt(input.get());
                }
                else
                {
                    length = input.getInt();
                }
                final byte[] type = new byte[typeLength];
                input.get(type);
                final boolean uri = (header & 7) == 1 && type[0] == 0x55;
                if (urisOnly && !uri)
                {
                    input.position(input.position() + length);
                    continue;
                }
                final byte[] payload = new byte[length];
                input.get(payload);

                if (uri)
                {
                    contents.add(new NDefUri(URI_PREFIXES.get(Byte.toUnsignedInt(payload[0]))
                            + new String(payload, 1, payload.length - 1, StandardCharsets.UTF_8)));
                }
                else if ((header & 7) == 1 && type[0] == 0x54)
                {
                    final int languageLength = payload[0] & 0x3F;
                    contents.add(new NDefText(new String(payload, 1 + languageLength,
                            payload.length - 1 - languageLength, StandardCharsets.UTF_8),
                            new String(payload, 1, languageLength, StandardCharsets.US_ASCII)));
                }
                else
                {
                    contents.add(switch (new String(type, StandardCharsets.US_ASCII))
                    {
                        case VCardCodec.MIME_TYPE -> VCardCodec.decode(payload);
                        case WifiCodec.MIME_TYPE -> WifiCodec.decode(payload);
                        default -> throw new NDefMessageException("Unsupported MIME type");
                    });
                }
            }
        }
        catch (final NDefValueException exception)
        {
            throw new NDefMessageException("NDEF payload cannot be represented: " + exception.getMessage(), exception);
        }
        return List.copyOf(contents);
    }

    /**
     * Extracts URI strings from supported records in message order.
     *
     * @param message the validated NDEF message
     * @return an immutable list of URI strings
     * @throws NDefMessageException if a URI payload is invalid
     * @throws NullPointerException if the message is null
     */
    public List<String> decodeURIs(final NDefMessage message)
    {
        return decode(message, true).stream()
                .map(NDefUri.class::cast).map(NDefUri::uri).toList();
    }

    static String utf8(final byte[] value)
    {
        try
        {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(value)).toString();
        }
        catch (final CharacterCodingException failure)
        {
            throw new NDefMessageException("Invalid UTF-8 payload", failure);
        }
    }
}
