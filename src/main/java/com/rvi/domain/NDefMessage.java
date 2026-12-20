package com.rvi.domain;

import com.rvi.domain.exception.NDefMessageException;
import com.rvi.domain.exception.NDefValueException;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * An immutable sequence of supported NDEF records without TLV framing.
 * The constructor checks record boundaries, flags, types and well-known payloads.
 * Use {@link com.rvi.application.NDefDecoder} to interpret URIs and MIME payloads.
 *
 * @param data the encoded bytes
 */
public record NDefMessage(byte[] data)
{
    private static final int MESSAGE_BEGIN_MASK = 0x80;
    private static final int MESSAGE_END_MASK = 0x40;
    private static final int CHUNKED_MASK = 0x20;
    private static final int SHORT_RECORD_MASK = 0x10;
    private static final int ID_PRESENT_MASK = 0x08;
    private static final int TYPE_NAME_FORMAT_MASK = 0x07;
    private static final int WELL_KNOWN_TYPE = 0x01;

    /**
     * Copies the input before validating the complete message.
     *
     * @throws NDefMessageException if the input is empty, malformed or uses unsupported record flags or types
     */
    public NDefMessage
    {
        if (data == null || data.length == 0)
        {
            throw new NDefMessageException("NDEF data is missing or empty");
        }

        data = data.clone();

        final ByteBuffer input = ByteBuffer.wrap(data);
        boolean firstRecord = true;

        while (input.hasRemaining())
        {
            if (input.remaining() < 2)
            {
                throw new NDefMessageException("Incomplete record header");
            }

            final int header = Byte.toUnsignedInt(input.get());
            final int typeLength = Byte.toUnsignedInt(input.get());
            final boolean messageBegin = (header & MESSAGE_BEGIN_MASK) != 0;
            final boolean messageEnd = (header & MESSAGE_END_MASK) != 0;
            final boolean chunked = (header & CHUNKED_MASK) != 0;
            final boolean shortRecord = (header & SHORT_RECORD_MASK) != 0;
            final boolean idPresent = (header & ID_PRESENT_MASK) != 0;
            final int typeNameFormat = header & TYPE_NAME_FORMAT_MASK;

            if (messageBegin != firstRecord || chunked || idPresent || (typeNameFormat != WELL_KNOWN_TYPE && typeNameFormat != 0x02))
            {
                throw new NDefMessageException("Unsupported or invalid record header");
            }

            final long payloadLength = readPayloadLength(input, shortRecord);

            if (typeLength == 0 || payloadLength < 1)
            {
                throw new NDefMessageException("Invalid NDEF content length");
            }

            if (typeLength + payloadLength > input.remaining())
            {
                throw new NDefMessageException("Record exceeds the available data");
            }

            final byte[] type = new byte[typeLength];
            input.get(type);
            if (typeNameFormat == WELL_KNOWN_TYPE)
            {
                final byte[] payload = new byte[(int) payloadLength];
                input.get(payload);
                validateWellKnown(type, payload);
            }
            else
            {
                final String mimeType = new String(type, StandardCharsets.US_ASCII);
                if (!mimeType.equals("text/vcard") && !mimeType.equals("application/vnd.wfa.wsc"))
                {
                    throw new NDefMessageException("Unsupported MIME type");
                }
                input.position(input.position() + (int) payloadLength);
            }

            if (messageEnd != !input.hasRemaining())
            {
                throw new NDefMessageException("Invalid message end flag");
            }

            firstRecord = false;
        }
    }

    private static void validateWellKnown(final byte[] type, final byte[] payload)
    {
        if (type.length != 1)
        {
            throw new NDefMessageException("Expected a one-byte well-known type");
        }

        if (type[0] == 0x55)
        {
            if (Byte.toUnsignedInt(payload[0]) > 0x23)
            {
                throw new NDefMessageException("Unsupported URI prefix");
            }

            decodeUtf8(payload, 1, payload.length);
        }
        else if (type[0] == 0x54)
        {
            final int status = Byte.toUnsignedInt(payload[0]);
            final int languageLength = status & 0x3F;

            if ((status & 0xC0) != 0 || languageLength == 0 || languageLength + 1 >= payload.length)
            {
                throw new NDefMessageException("Expected a UTF-8 text value with a language and text");
            }

            final String language = decodeUtf8(payload, 1, languageLength + 1);
            final String text = decodeUtf8(payload, languageLength + 1, payload.length);

            try
            {
                new NDefText(text, language);
            }
            catch (final NDefValueException exception)
            {
                throw new NDefMessageException("Invalid text language", exception);
            }
        }
        else
        {
            throw new NDefMessageException("Unsupported well-known type");
        }
    }

    private static String decodeUtf8(final byte[] data, final int start, final int end)
    {
        try
        {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data, start, end - start)).toString();
        }
        catch (final CharacterCodingException exception)
        {
            throw new NDefMessageException("Invalid UTF-8 content", exception);
        }
    }

    private static long readPayloadLength(final ByteBuffer input, final boolean shortRecord)
    {
        if (shortRecord)
        {
            if (input.remaining() < 1)
            {
                throw new NDefMessageException("Incomplete payload length");
            }

            return Byte.toUnsignedInt(input.get());
        }
        else
        {
            if (input.remaining() < Integer.BYTES)
            {
                throw new NDefMessageException("Incomplete payload length");
            }

            return Integer.toUnsignedLong(input.getInt());
        }
    }

    /** Returns the encoded length without exposing the payload. */
    @Override
    public String toString()
    {
        return "NDefMessage[length=" + data.length + "]";
    }

    /**
     * Compares this value with another object.
     *
     * @param other the object to compare with
     * @return true if the objects have equal values
     */
    @Override
    public boolean equals(final Object other)
    {
        return other instanceof NDefMessage message && Arrays.equals(data, message.data);
    }

    /**
     * Returns a hash code based on the message bytes.
     *
     * @return the hash code
     */
    @Override
    public int hashCode()
    {
        return Arrays.hashCode(data);
    }

    /**
     * Returns a defensive copy of the validated NDEF bytes.
     *
     * @return a new byte array
     */
    @Override
    public byte[] data()
    {
        return data.clone();
    }
}
