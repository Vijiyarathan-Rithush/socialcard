package com.rvi.service;

import com.rvi.application.NDefDecoder;
import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefContent;
import com.rvi.domain.NDefMessage;

import java.util.List;

/**
 * Defines the card connection lifecycle and NDEF operations.
 *
 * Create a service with {@link com.rvi.service.ReaderService#create()}, connect with a card present, and close it with try-with-resources. Encoding can be done before connecting.
 *
 * <p>Example with the corresponding types imported
 * <pre>{@code
 * try (final IReaderService reader = ReaderService.create())
 * {
 *     reader.connect();
 *     reader.writeURI("https://example.org");
 *     System.out.println(reader.readURIs());
 * }
 * }</pre>
 */
public interface IReaderService extends AutoCloseable
{
    /**
     * Opens the selected card connection. Place the card on the reader first.
     *
     * @throws com.rvi.application.exception.ReaderServiceException if the reader or card is unavailable
     */
    void connect();

    /**
     * Releases the owned connection. Repeated calls are safe.
     */
    void disconnect();

    /**
     * Encodes one absolute URI without accessing hardware.
     *
     * @param message the absolute URI, including its scheme
     * @return the encoded NDEF message
     * @throws com.rvi.application.exception.NDefEncodingException if URI input is missing or invalid
     */
    NDefMessage encodeURI(String message);

    /**
     * Encodes absolute URIs in the supplied order without accessing hardware.
     *
     * @param urls the nonempty list of absolute URIs
     * @return the encoded NDEF message
     * @throws com.rvi.application.exception.NDefEncodingException if URI input is missing or invalid
     */
    NDefMessage encodeURIs(List<String> urls);

    /**
     * Reads the validated NDEF bytes from the connected card. Use {@link #readContents()} for typed values.
     *
     * @return the validated message
     * @throws com.rvi.application.exception.ReaderServiceException if the read fails
     */
    NDefMessage read();

    /**
     * Writes and verifies a message. A factory-blank Classic 1K can be initialized
     * automatically, changing its sector permissions. After an interruption,
     * reconnect and inspect the intended card before retrying.
     *
     * @param message the message to write
     * @throws com.rvi.application.exception.CardCapacityException if the message does not fit
     * @throws com.rvi.application.exception.ReaderServiceException if the operation fails
     */
    void write(NDefMessage message);

    /**
     * Reads and decodes supported URI, text, contact and Wi-Fi records in order.
     *
     * @return the decoded content values
     * @throws com.rvi.domain.exception.NDefMessageException if typed decoding fails
     */
    default List<NDefContent> readContents()
    {
        return new NDefDecoder().decode(read());
    }

    /**
     * Reads URI records in order, skipping other supported content types.
     *
     * @return the URI strings
     * @throws com.rvi.domain.exception.NDefMessageException if a URI payload is invalid
     */
    default List<String> readURIs()
    {
        return new NDefDecoder().decodeURIs(read());
    }

    /**
     * Encodes an absolute URI and delegates to {@link #write(NDefMessage)}, including Classic initialization.
     *
     * @param uri the absolute URI to write
     * @throws com.rvi.application.exception.ReaderServiceException if the write fails
     */
    default void writeURI(final String uri)
    {
        write(encodeURI(uri));
    }

    /**
     * Releases the owned connection when leaving a try-with-resources block.
     */
    @Override
    void close();

    /**
     * Initializes a factory-blank Classic 1K for public NDEF access and verifies the first message. This changes sector configuration. Use an owned factory-blank card and keep it on the reader throughout.
     *
     * @param message the first NDEF message
     * @throws com.rvi.application.exception.ReaderServiceException if initialization cannot be verified
     */
    default void initializeBlankClassic(final NDefMessage message)
    {
        throw new ReaderServiceException("Initialization requires a factory-blank MIFARE Classic 1K");
    }
}
