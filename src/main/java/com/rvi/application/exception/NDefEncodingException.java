package com.rvi.application.exception;

/**
 * Reports a failure while encoding typed NDEF content.
 *
 * Check the input values and record list before attempting card I/O.
 */
public class NDefEncodingException extends RuntimeException
{
    /**
     * Creates an exception describing the failure.
     *
     * @param message the validated NDEF message
     */
    public NDefEncodingException(String message)
    {
        super(message);
    }

    /**
     * Creates an exception describing the failure.
     *
     * @param message the validated NDEF message
     * @param cause the underlying failure
     */
    public NDefEncodingException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
