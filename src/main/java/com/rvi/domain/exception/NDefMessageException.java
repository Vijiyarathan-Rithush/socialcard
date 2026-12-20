package com.rvi.domain.exception;

/**
 * Reports invalid or unsupported NDEF message bytes.
 *
 * A message must contain complete supported records in the correct order.
 */
public final class NDefMessageException extends RuntimeException
{
    @java.io.Serial
    private static final long serialVersionUID = 3774996139996377823L;

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     */
    public NDefMessageException(final String message)
    {
        super(message);
    }

    /**
     * Describes a malformed record and preserves its validation failure.
     *
     * @param message the reason decoding failed
     * @param cause the original validation or character decoding error
     */
    public NDefMessageException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
