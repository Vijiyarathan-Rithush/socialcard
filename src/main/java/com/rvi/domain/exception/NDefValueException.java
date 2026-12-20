package com.rvi.domain.exception;

/**
 * Reports an invalid value in a typed NDEF record.
 *
 * Check the constructor or builder requirements for the relevant content type.
 */
public final class NDefValueException extends RuntimeException
{
    /**
     * Creates an exception describing the failure.
     *
     * @param message the validated NDEF message
     */
    public NDefValueException(final String message)
    {
        super(message);
    }

    /**
     * Creates an exception describing the failure.
     *
     * @param message the validated NDEF message
     * @param cause the underlying failure
     */
    public NDefValueException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
