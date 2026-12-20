package com.rvi.application.exception;

/**
 * Reports a failure while encoding typed NDEF content.
 *
 * Check the input values and record list before attempting card I/O.
 */
public class NDefEncodingException extends RuntimeException
{
    @java.io.Serial
    private static final long serialVersionUID = -2640300906580223238L;

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     */
    public NDefEncodingException(final String message)
    {
        super(message);
    }

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     * @param cause the underlying failure
     */
    public NDefEncodingException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
