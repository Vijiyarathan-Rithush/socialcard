package com.rvi.application.exception;

/**
 * Reports an invalid or unsupported NDEF TLV layout.
 *
 * Check the type, declared length and terminator of the supplied bytes.
 */
public final class TlvException extends RuntimeException
{
    @java.io.Serial
    private static final long serialVersionUID = 7090214459870704292L;

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     */
    public TlvException(final String message)
    {
        super(message);
    }
}
