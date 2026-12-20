package com.rvi.application.exception;

/**
 * Reports a transport failure or an unverified card update. A write may already have
 * changed memory. Reconnect to the intended card and inspect it before retrying.
 */
public final class CardCommunicationException extends ReaderServiceException
{
    @java.io.Serial
    private static final long serialVersionUID = 1L;

    /**
     * Reports a failed exchange or verification.
     *
     * @param message the operation and failure details
     * @param cause the underlying failure, or {@code null} for an unexpected response
     */
    public CardCommunicationException(final String message, final Throwable cause)
    {
        super(message, cause);
    }
}
