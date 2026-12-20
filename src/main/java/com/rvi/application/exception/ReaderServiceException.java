package com.rvi.application.exception;

/**
 * Reports a reader discovery, connection or card-operation failure.
 *
 * Inspect the cause when available. After an interrupted write, reconnect to the intended card and inspect its contents before retrying.
 */
public class ReaderServiceException extends RuntimeException
{
    @java.io.Serial
    private static final long serialVersionUID = 7466127663577506909L;

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     */
    public ReaderServiceException(final String message)
    {
        super(message);
    }

    /**
     * Creates an exception describing the failure.
     *
     * @param message the reason for the failure
     * @param cause the underlying failure
     */
    public ReaderServiceException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
