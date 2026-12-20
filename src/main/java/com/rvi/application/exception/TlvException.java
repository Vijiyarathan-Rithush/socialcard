package com.rvi.application.exception;

/**
 * Reports an invalid or unsupported NDEF TLV layout.
 *
 * Check the type, declared length and terminator of the supplied bytes.
 */
public final class TlvException extends RuntimeException
{
    /**
     * Creates an exception describing the failure.
     *
     * @param message the validated NDEF message
     */
    public TlvException(final String message)
    {
        super(message);
    }
}
