package com.rvi.domain.exception;

/**
 * Reports an invalid value in a typed NDEF record.
 *
 * Check the constructor or builder requirements for the relevant content type.
 */
public final class NDefValueException extends RuntimeException
{
    @java.io.Serial
    private static final long serialVersionUID = 1381685113658216593L;

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     */
    public NDefValueException(final String message)
    {
        super(message);
    }

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     * @param cause the underlying failure
     */
    public NDefValueException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
