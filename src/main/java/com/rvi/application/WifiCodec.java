package com.rvi.application;

import com.rvi.domain.NDefWifi;
import com.rvi.domain.WifiAuthentication;
import com.rvi.domain.WifiEncryption;
import com.rvi.domain.exception.NDefMessageException;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Converts the supported application/vnd.wfa.wsc payload between bytes and its typed value. */
final class WifiCodec
{
    static final String MIME_TYPE = "application/vnd.wfa.wsc";

    private WifiCodec()
    {
    }

    static byte[] encode(final NDefWifi value)
    {
        final ByteArrayOutputStream credential = new ByteArrayOutputStream();
        attribute(credential, 0x1026, new byte[] {1});
        attribute(credential, 0x1045, value.ssid().getBytes(StandardCharsets.UTF_8));

        if (value.authentication() == WifiAuthentication.OPEN)
        {
            attribute(credential, 0x1003, new byte[] {0, 1});
            attribute(credential, 0x100F, new byte[] {0, 1});
        }
        else
        {
            attribute(credential, 0x1003, new byte[] {0, 0x20});
            attribute(credential, 0x100F, new byte[] {0, 8});
        }

        attribute(credential, 0x1027, value.password().getBytes(StandardCharsets.US_ASCII));
        attribute(credential, 0x1020, new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});

        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        attribute(payload, 0x104A, new byte[] {0x10});
        attribute(payload, 0x100E, credential.toByteArray());

        return payload.toByteArray();
    }

    private static void attribute(final ByteArrayOutputStream output, final int type, final byte[] data)
    {
        output.writeBytes(ByteBuffer.allocate(4).putShort((short) type).putShort((short) data.length).array());
        output.writeBytes(data);
    }

    static NDefWifi decode(final byte[] payload)
    {
        final Map<Integer, byte[]> outer = attributes(payload);
        final byte[] credential = required(outer, 0x100E);
        final Map<Integer, byte[]> fields = attributes(credential);
        checkLength(outer, 0x104A, 1);
        checkLength(fields, 0x1026, 1);
        checkLength(fields, 0x1020, 6);
        final int authentication = unsignedShort(required(fields, 0x1003));
        final int encryption = unsignedShort(required(fields, 0x100F));

        final String ssid = NDefDecoder.utf8(required(fields, 0x1045));
        final String key = new String(required(fields, 0x1027), StandardCharsets.US_ASCII);
        if (authentication == 1 && encryption == 1)
        {
            return new NDefWifi(ssid, WifiAuthentication.OPEN, WifiEncryption.NONE, key);
        }
        if (authentication == 0x20 && encryption == 8)
        {
            return new NDefWifi(ssid, WifiAuthentication.WPA2_PERSONAL, WifiEncryption.AES, key);
        }
        throw new NDefMessageException("Only open or WPA2-Personal/AES Wi-Fi credentials are supported");
    }

    private static void checkLength(final Map<Integer, byte[]> fields, final int type, final int expected)
    {
        final byte[] value = fields.get(type);
        if (value != null && value.length != expected)
        {
            throw new NDefMessageException("Invalid Wi-Fi attribute length for " + Integer.toHexString(type));
        }
    }

    private static Map<Integer, byte[]> attributes(final byte[] payload)
    {
        final ByteBuffer input = ByteBuffer.wrap(payload);
        final Map<Integer, byte[]> fields = new HashMap<>();
        while (input.hasRemaining())
        {
            if (input.remaining() < 4)
            {
                throw new NDefMessageException("Incomplete Wi-Fi attribute header");
            }
            final int type = Short.toUnsignedInt(input.getShort());
            final int length = Short.toUnsignedInt(input.getShort());

            if (length > input.remaining())
            {
                throw new NDefMessageException("Wi-Fi attribute exceeds payload");
            }
            final byte[] value = new byte[length];
            input.get(value);

            if (fields.putIfAbsent(type, value) != null)
            {
                throw new NDefMessageException("Duplicate Wi-Fi attribute; multiple credentials are unsupported");
            }
        }

        return fields;
    }

    private static byte[] required(final Map<Integer, byte[]> fields, final int key)
    {
        final byte[] value = fields.get(key);
        if (value == null)
        {
            throw new NDefMessageException("Missing Wi-Fi attribute: " + Integer.toHexString(key));
        }

        return value;
    }

    private static int unsignedShort(final byte[] value)
    {
        if (value.length != 2)
        {
            throw new NDefMessageException("Expected a two-byte Wi-Fi attribute");
        }
        return Short.toUnsignedInt(ByteBuffer.wrap(value).getShort());
    }
}
