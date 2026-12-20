package com.rvi.domain.exception;

/**
 * Reports invalid or unsupported NDEF message bytes.
 *
 * A message must contain complete supported records in the correct order.
 */
public final class NDefMessageException extends RuntimeException
{
    /**
     * Creates an exception describing the failure.
     *
     * @param message the validated NDEF message
     */
    public NDefMessageException(final String message)
    {
        super(message);
    }
}
