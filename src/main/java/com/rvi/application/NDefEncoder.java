package com.rvi.application;

import com.rvi.application.exception.NDefEncodingException;
import com.rvi.domain.NDefContact;
import com.rvi.domain.NDefContent;
import com.rvi.domain.NDefMessage;
import com.rvi.domain.NDefText;
import com.rvi.domain.NDefUri;
import com.rvi.domain.NDefWifi;
import com.rvi.domain.exception.NDefValueException;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Encodes typed content as a validated NDEF message without a reader.
 *
 * Record order follows the input list. Use {@link com.rvi.application.TlvEncoder} when a tag-memory wrapper is needed.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * final NDefMessage message = new NDefEncoder().encodeURIs(
 *         List.of("https://example.org", "tel:+41791234567"));
 * }</pre>
 */
public final class NDefEncoder
{
    private static final int MAX_SHORT_PAYLOAD_LENGTH = 0xFF;
    private static final int SHORT_RECORD_MASK = 0x10;
    private static final int MESSAGE_BEGIN_MASK = 0x80;
    private static final int MESSAGE_END_MASK = 0x40;

    /** Creates a stateless encoder that can be shared between threads. */
    public NDefEncoder()
    {
    }

    /**
     * Encodes one absolute URI without accessing a reader.
     *
     * @param url the absolute URI to encode
     * @return the encoded NDEF message
     * @throws NDefEncodingException if input is missing or invalid
     */
    public NDefMessage encodeURI(final String url)
    {
        if (url == null)
        {
            throw new NDefEncodingException("URL is null");
        }

        return encodeURIs(List.of(url));
    }

    /**
     * Encodes absolute URIs in their supplied order without accessing a reader.
     *
     * @param urls the nonempty list of absolute URIs
     * @return the encoded NDEF message
     * @throws NDefEncodingException if input is missing or invalid
     */
    public NDefMessage encodeURIs(final List<String> urls)
    {
        if (urls == null || urls.isEmpty())
        {
            throw new NDefEncodingException("URLs are missing");
        }

        final List<NDefContent> contents = new ArrayList<>();

        for (final String url : urls)
        {
            if (url == null || url.isBlank())
            {
                throw new NDefEncodingException("URL is null or blank");
            }

            try
            {
                final NDefUri value = new NDefUri(url);

                contents.add(value);
            }
            catch (final NDefValueException exception)
            {
                throw new NDefEncodingException("Invalid URI: " + exception.getMessage(), exception);
            }
        }

        return encode(contents);
    }

    /**
     * Encodes the ordered content values into an NDEF message without accessing hardware.
     *
     * @param contents the ordered, nonempty content values
     * @return the encoded NDEF message
     * @throws NDefEncodingException if input is missing or invalid
     */
    public NDefMessage encode(final List<NDefContent> contents)
    {
        if (contents == null || contents.isEmpty())
        {
            throw new NDefEncodingException("NDEF contents are missing");
        }

        final ByteArrayOutputStream output = new ByteArrayOutputStream();

        int index = 0;
        for (final NDefContent content : contents)
        {
            if (content == null)
            {
                throw new NDefEncodingException("NDEF content is missing");
            }

            final EncodedValue value = switch (content)
            {
                case NDefUri uri -> encodeUri(uri);
                case NDefText text -> encodeText(text);
                case NDefContact contact -> new EncodedValue(0x02, VCardCodec.MIME_TYPE.getBytes(StandardCharsets.US_ASCII),
                        VCardCodec.encode(contact));
                case NDefWifi wifi -> new EncodedValue(0x02, WifiCodec.MIME_TYPE.getBytes(StandardCharsets.US_ASCII),
                        WifiCodec.encode(wifi));
            };

            final boolean shortPayload = value.payload().length <= MAX_SHORT_PAYLOAD_LENGTH;
            int header = value.typeNameFormat();

            if (index == 0)
            {
                header |= MESSAGE_BEGIN_MASK;
            }

            if (index == contents.size() - 1)
            {
                header |= MESSAGE_END_MASK;
            }

            if (shortPayload)
            {
                header |= SHORT_RECORD_MASK;
            }

            output.write(header);
            output.write(value.type().length);

            if (shortPayload)
            {
                output.write(value.payload().length);
            }
            else
            {
                output.writeBytes(ByteBuffer.allocate(Integer.BYTES).putInt(value.payload().length).array());
            }

            output.writeBytes(value.type());
            output.writeBytes(value.payload());
            index++;
        }

        return new NDefMessage(output.toByteArray());
    }

    private EncodedValue encodeUri(final NDefUri value)
    {
        final String uri = value.uri();
        final String suffix;
        final int prefix;

        if (uri.regionMatches(true, 0, "https://", 0, 8))
        {
            prefix = 0x04;
            suffix = uri.substring(8);
        }
        else if (uri.regionMatches(true, 0, "http://", 0, 7))
        {
            prefix = 0x03;
            suffix = uri.substring(7);
        }
        else
        {
            prefix = 0x00;
            suffix = uri;
        }

        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(prefix);
        payload.writeBytes(suffix.getBytes(StandardCharsets.UTF_8));

        return new EncodedValue(0x01, new byte[] {0x55}, payload.toByteArray());
    }

    private EncodedValue encodeText(final NDefText value)
    {
        final byte[] language = value.language().getBytes(StandardCharsets.US_ASCII);
        final ByteArrayOutputStream payload = new ByteArrayOutputStream();
        payload.write(language.length);
        payload.writeBytes(language);
        payload.writeBytes(value.text().getBytes(StandardCharsets.UTF_8));

        return new EncodedValue(0x01, new byte[] {0x54}, payload.toByteArray());
    }

    private record EncodedValue(int typeNameFormat, byte[] type, byte[] payload)
    {
    }
}
