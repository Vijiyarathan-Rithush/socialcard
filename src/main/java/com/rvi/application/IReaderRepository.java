package com.rvi.application;

import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;

import javax.smartcardio.CardException;

/**
 * Defines the transport boundary for reading and writing NDEF messages.
 *
 * Implementations communicate with a card through a reader. Callers must manage the underlying connection lifecycle. Application code can usually use {@link com.rvi.service.IReaderService}.
 */
public interface IReaderRepository
{
    /**
     * Reads the validated NDEF bytes from the connected card. Use {@link com.rvi.application.NDefDecoder} for typed values.
     *
     * @return the validated message
     * @throws com.rvi.application.exception.ReaderServiceException if the read fails
     * @throws javax.smartcardio.CardException if card communication fails
     */
    NDefMessage read() throws CardException;
    /**
     * Writes and verifies a message. A factory-blank Classic 1K can be initialized
     * automatically, changing its sector permissions. After an interruption,
     * reconnect and inspect the intended card before retrying.
     *
     * @param message the message to write
     * @throws com.rvi.application.exception.CardCapacityException if the message does not fit
     * @throws com.rvi.application.exception.ReaderServiceException if the operation fails
     * @throws javax.smartcardio.CardException if card communication fails
     */
    void write(NDefMessage message) throws CardException;

    /**
     * Initializes a factory-blank Classic 1K for public NDEF access and verifies the first message. This changes sector configuration. Use an owned factory-blank card and keep it on the reader throughout.
     *
     * @param message the first NDEF message
     * @throws com.rvi.application.exception.ReaderServiceException if initialization cannot be verified
     * @throws javax.smartcardio.CardException if card communication fails
     */
    default void initializeBlankClassic(final NDefMessage message) throws CardException
    {
        throw new ReaderServiceException("Initialization requires a factory-blank MIFARE Classic 1K");
    }
}
