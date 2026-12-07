package com.rvi.application;

import com.rvi.application.exception.ReaderServiceException;
import com.rvi.domain.NDefMessage;

import javax.smartcardio.CardException;

public interface IReaderRepository
{
    NDefMessage read() throws CardException;
    void write(NDefMessage message) throws CardException;

    /** Initializes a factory-blank Classic 1K, writes its first NDEF message and verifies it. */
    default void initializeBlankClassic(final NDefMessage message) throws CardException
    {
        throw new ReaderServiceException("Initialization requires a factory-blank MIFARE Classic 1K");
    }
}
