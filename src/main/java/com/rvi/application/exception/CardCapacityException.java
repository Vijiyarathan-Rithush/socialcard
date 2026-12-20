package com.rvi.application.exception;

/**
 * Reports that a message exceeds the available card capacity.
 *
 * Reduce the encoded message size or select a card with sufficient writable space.
 */
public final class CardCapacityException extends ReaderServiceException
{
    @java.io.Serial
    private static final long serialVersionUID = -5985347331644925411L;

    /**
     * Creates an exception describing the failure.
     *
     * @param requiredBytes the required number of bytes
     * @param availableBytes the available number of bytes
     */
    public CardCapacityException(final int requiredBytes, final int availableBytes)
    {
        super("Message requires %d bytes, but only %d bytes are available".formatted(requiredBytes, availableBytes));
    }
}
